package dev.detekt.core.cache

import com.intellij.lang.ASTNode
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDeclarationWithBody
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtTypeAlias

internal class Piece(
    val digest: String,
    val mentions: Set<String>,
    val supers: Set<String> = emptySet(),
    val sealed: Boolean = false,
)

internal class Declared(val visible: Map<String, Piece>, val hidden: Map<String, Piece> = emptyMap())

internal class SourceFacts(val declared: Declared, val words: Set<String>)

internal fun sourceFactsOf(file: KtFile): SourceFacts = SourceFactsReader(file).read()

internal fun sourceKeyOf(file: KtFile): String = "${file.packageFqName.asString().replace('.', '/')}/${file.name}"

private class SourceFactsReader(private val file: KtFile) {
    private val visible = LinkedHashMap<String, PieceBuilder>()
    private val hidden = LinkedHashMap<String, PieceBuilder>()

    private val namedImports: Map<String, List<String>> =
        file.importDirectives.filterNot { it.isAllUnder }
            .groupBy({ it.importPath?.importedName?.asString().orEmpty() }, { it.text })

    private val context: String = buildString {
        append(file.packageFqName.asString())
        file.importDirectives.filter { it.isAllUnder }.map { it.text }.sorted().forEach { append('|').append(it) }
        file.fileAnnotationList?.let { append('|').append(it.text) }
    }

    fun read(): SourceFacts {
        file.declarations.forEach { add(it, "", false) }
        val words = HashSet<String>()
        forEachCodeLeaf(file.node, emptySet()) { leaf, text ->
            if (leaf?.elementType == KtTokens.IDENTIFIER) words += text.trim('`')
        }
        return SourceFacts(Declared(visible.built(), hidden.built()), words)
    }

    private fun Map<String, PieceBuilder>.built(): Map<String, Piece> =
        mapValues { (_, builder) -> builder.build(context, namedImports) }

    private fun add(declaration: KtDeclaration, container: String, insideHidden: Boolean) {
        val isHidden = insideHidden || declaration.hasModifier(KtTokens.PRIVATE_KEYWORD)
        when (declaration) {
            is KtClassOrObject -> addClass(declaration, container, isHidden)

            is KtNamedFunction -> addNamed(declaration, container, isHidden)

            is KtProperty -> addNamed(declaration, container, isHidden)

            is KtTypeAlias -> addNamed(declaration, container, isHidden)

            is KtDestructuringDeclaration ->
                declaration.entries.forEach { entry ->
                    entry.name?.let { piece(it, isHidden).add(container, declaration.node) }
                }

            else -> Unit
        }
    }

    private fun addNamed(declaration: KtNamedDeclaration, container: String, isHidden: Boolean) {
        val name = declaration.name ?: return
        piece(name, isHidden).add(container, declaration.node, unseenParts(declaration))
    }

    private fun addClass(declaration: KtClassOrObject, container: String, isHidden: Boolean) {
        val name = declaration.name ?: "Companion"
        val header = piece(name, isHidden)
        header.add(container, declaration.node, setOfNotNull(declaration.body?.node))
        header.supers += declaration.superTypeListEntries.mapNotNull { it.typeAsUserType?.referencedName }
        header.sealed = header.sealed || declaration.hasModifier(KtTokens.SEALED_KEYWORD)
        val path = "$container.$name"
        declaration.primaryConstructorParameters.filter { it.hasValOrVar() }.forEach { parameter ->
            val hiddenParameter = isHidden || parameter.hasModifier(KtTokens.PRIVATE_KEYWORD)
            piece(parameter.name ?: return@forEach, hiddenParameter).add(path, parameter.node)
        }
        if (declaration is KtEnumEntry) return
        val isInterface = declaration is KtClass && declaration.isInterface()
        declaration.declarations.forEach { member ->
            when {
                member is KtEnumEntry -> header.addText(member.name.orEmpty())

                member is KtSecondaryConstructor || member.isAbstractIn(isInterface) ->
                    header.add(path, member.node, unseenParts(member))
            }
            add(member, path, isHidden)
        }
    }

    private fun piece(name: String, isHidden: Boolean): PieceBuilder =
        (if (isHidden) hidden else visible).getOrPut(name, ::PieceBuilder)
}

private fun KtDeclaration.isAbstractIn(isInterface: Boolean): Boolean =
    when (this) {
        is KtNamedFunction -> hasModifier(KtTokens.ABSTRACT_KEYWORD) || (isInterface && !hasBody())
        is KtProperty -> hasModifier(KtTokens.ABSTRACT_KEYWORD) || (isInterface && getter == null)
        else -> false
    }

private fun unseenParts(declaration: KtDeclaration): Set<ASTNode> =
    when (declaration) {
        is KtProperty -> {
            val typed = declaration.typeReference != null
            val initializer = declaration.initializer.takeIf { typed && !declaration.hasReadableInitializer() }
            val accessors = declaration.accessors.filter { typed || it.hasBlockBody() }.map { it.bodyExpression }
            (accessors + initializer).mapNotNullTo(HashSet()) { it?.node }
        }

        is KtDeclarationWithBody -> setOfNotNull(declaration.bodyExpression?.takeIf { declaration.hidesBody() }?.node)

        else -> emptySet()
    }

private fun KtProperty.hasReadableInitializer(): Boolean =
    hasModifier(KtTokens.CONST_KEYWORD) ||
        initializer is KtConstantExpression ||
        initializer is KtStringTemplateExpression ||
        initializer is KtNameReferenceExpression

private fun KtDeclarationWithBody.hidesBody(): Boolean =
    if (hasBlockBody()) {
        bodyExpression?.text?.contains("contract") != true
    } else {
        this !is KtCallableDeclaration || typeReference != null
    }

private class PieceBuilder {
    val supers = HashSet<String>()
    var sealed = false
    private val text = StringBuilder()
    private val mentions = HashSet<String>()

    fun add(container: String, node: ASTNode, unseen: Set<ASTNode> = emptySet()) {
        text.append(container).append('|')
        forEachCodeLeaf(node, unseen) { leaf, code ->
            text.append(code).append(' ')
            val isMention = leaf != null && leaf.elementType == KtTokens.IDENTIFIER && !leaf.isDeclaredName()
            if (isMention) mentions += code.trim('`')
        }
    }

    fun addText(value: String) {
        text.append('|').append(value)
    }

    fun build(context: String, namedImports: Map<String, List<String>>): Piece {
        val imports = mentions.flatMap { namedImports[it].orEmpty() }.sorted()
        val imported = imports.flatMap { it.split('.', ' ') }.map { it.trim('`') }
        return Piece(digestOf("$context|$text|$imports"), mentions + imported, supers, sealed)
    }
}

private fun ASTNode.isDeclaredName(): Boolean = (treeParent?.psi as? KtNamedDeclaration)?.nameIdentifier?.node === this

private fun forEachCodeLeaf(node: ASTNode, unseen: Set<ASTNode>, action: (ASTNode?, String) -> Unit) {
    val element = node.psi
    if (element is PsiComment || element is PsiWhiteSpace) return
    if (node in unseen) {
        action(null, "{}")
        return
    }
    var child = node.firstChildNode
    if (child == null && node.textLength > 0) action(node, node.text)
    while (child != null) {
        forEachCodeLeaf(child, unseen, action)
        child = child.treeNext
    }
}
