package dev.detekt.api.internal

import com.intellij.lang.ASTNode
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.impl.source.tree.LeafPsiElement
import dev.detekt.api.DetektVisitor
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import java.lang.reflect.Method
import java.util.IdentityHashMap

class SubtreeIndex private constructor(private val kinds: Map<ASTNode, ElementKinds>) {

    private val remembered = HashMap<Any, Any>()

    internal fun mayContain(node: ASTNode, handled: ElementKinds): Boolean = kinds[node]?.intersects(handled) ?: true

    companion object {
        private val key = Key.create<SubtreeIndex>("detekt.subtreeIndex")

        fun <R> use(file: KtFile, block: () -> R): R {
            val kinds = IdentityHashMap<ASTNode, ElementKinds>()
            collect(file.node, kinds)
            file.putUserData(key, SubtreeIndex(kinds))
            try {
                return block()
            } finally {
                file.putUserData(key, null)
            }
        }

        fun <T : Any> oncePerFile(file: KtFile, key: Class<T>, compute: () -> T): T {
            val index = of(file) ?: return compute()
            return key.cast(index.remembered.getOrPut(key, compute))
        }

        internal fun of(element: PsiElement): SubtreeIndex? = element.containingFile?.getUserData(key)

        private fun collect(node: ASTNode, target: MutableMap<ASTNode, ElementKinds>): ElementKinds {
            val element = node as? PsiElement ?: node.psi
            var kinds = if (element == null) ElementKinds.NONE else KindsOfElement[element.javaClass]
            var child = node.firstChildNode
            while (child != null) {
                kinds = kinds.union(
                    if (child is LeafPsiElement) KindsOfElement[child.javaClass] else collect(child, target)
                )
                child = child.treeNext
            }
            target[node] = kinds
            return kinds
        }
    }
}

internal class ElementKinds private constructor(private val low: Long, private val high: Long) {

    fun intersects(other: ElementKinds): Boolean = ((low and other.low) or (high and other.high)) != 0L

    fun containsAll(other: ElementKinds): Boolean = (low or other.low) == low && (high or other.high) == high

    fun union(other: ElementKinds): ElementKinds =
        when {
            containsAll(other) -> this
            other.containsAll(this) -> other
            else -> ElementKinds(low or other.low, high or other.high)
        }

    companion object {
        val NONE = ElementKinds(0L, 0L)
        val ALL = ElementKinds(-1L, -1L)

        private const val LAST_BIT = 2 * Long.SIZE_BITS - 1

        fun of(indices: Iterable<Int>): ElementKinds =
            indices.fold(NONE) { kinds, index -> kinds.union(single(index.coerceAtMost(LAST_BIT))) }

        private fun single(bit: Int): ElementKinds =
            if (bit < Long.SIZE_BITS) {
                ElementKinds(1L shl bit, 0L)
            } else {
                ElementKinds(0L, 1L shl (bit - Long.SIZE_BITS))
            }
    }
}

internal object HandledKinds : ClassValue<ElementKinds>() {
    override fun computeValue(type: Class<*>): ElementKinds =
        try {
            val overridden = visitFunctions(type)
                .filterNot { it.declaringClass.isAssignableFrom(DetektVisitor::class.java) }
                .mapTo(mutableSetOf()) { it.parameterTypes.single() }
            if (PsiElement::class.java in overridden) {
                ElementKinds.ALL
            } else {
                ElementKinds.of(visitedTypes.indices.filter { visitedTypes[it] in overridden })
            }
        } catch (_: LinkageError) {
            ElementKinds.ALL
        } catch (_: SecurityException) {
            ElementKinds.ALL
        }
}

private object KindsOfElement : ClassValue<ElementKinds>() {
    override fun computeValue(type: Class<*>): ElementKinds =
        ElementKinds.of(visitedTypes.indices.filter { visitedTypes[it].isAssignableFrom(type) })
}

private val visitedTypes: List<Class<*>> =
    visitFunctions(KtTreeVisitorVoid::class.java)
        .map { it.parameterTypes.single() }
        .distinct()
        .sortedBy { it.name }

private fun visitFunctions(type: Class<*>): List<Method> =
    type.methods.filter { method ->
        method.name.startsWith("visit") &&
            method.parameterCount == 1 &&
            PsiElement::class.java.isAssignableFrom(method.parameterTypes.single())
    }
