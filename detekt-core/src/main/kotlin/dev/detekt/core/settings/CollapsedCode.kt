package dev.detekt.core.settings

import com.intellij.lang.ASTNode
import com.intellij.psi.impl.source.tree.CompositeElement
import com.intellij.psi.impl.source.tree.LazyParseableElement
import java.lang.reflect.Field
import java.util.function.Supplier

/** Keeps blocks and lambdas of finished files as text instead of as a syntax tree. Kotlin can parse it again. */
internal object CollapsedCode {
    private val firstChild = field(CompositeElement::class.java, "firstChild")
    private val lastChild = field(CompositeElement::class.java, "lastChild")
    private val text = field(LazyParseableElement::class.java, "myText")
    private val parsed = field(LazyParseableElement::class.java, "myParsed")
    private val canCollapse = listOf(firstChild, lastChild, text, parsed).none { it == null }

    fun collapse(node: ASTNode) {
        if (node is LazyParseableElement) {
            replaceByText(node)
            return
        }
        var child = node.firstChildNode
        while (child != null) {
            collapse(child)
            child = child.treeNext
        }
    }

    private fun replaceByText(element: LazyParseableElement) {
        if (!canCollapse || !element.isParsed) return
        val source: CharSequence = element.text
        firstChild?.set(element, null)
        lastChild?.set(element, null)
        text?.set(element, Supplier { source })
        parsed?.setBoolean(element, false)
    }

    private fun field(owner: Class<*>, name: String): Field? =
        try {
            owner.getDeclaredField(name).apply { isAccessible = true }
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
}
