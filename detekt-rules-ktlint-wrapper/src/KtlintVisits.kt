package dev.detekt.rules.ktlintwrapper

import com.intellij.lang.ASTNode
import io.github.ktlint.core.ruleset.standard.StandardRule

internal class KtlintVisits(root: ASTNode) {
    private val nodes = ArrayList<ASTNode>()
    private var steps = IntArray(INITIAL_STEPS)
    private var size = 0

    init {
        record(root)
    }

    fun replay(rule: StandardRule) {
        val hooks = VisitHooks[rule.javaClass]
        if (hooks.after) {
            replay(if (hooks.before) rule::beforeVisitChildNodes else null, rule::afterVisitChildNodes)
        } else if (hooks.before) {
            for (node in nodes) rule.beforeVisitChildNodes(node)
        }
    }

    fun replay(before: ((ASTNode) -> Unit)?, after: ((ASTNode) -> Unit)?) {
        if (after == null) {
            if (before != null) for (node in nodes) before(node)
            return
        }
        for (index in 0 until size) {
            val step = steps[index]
            if (step < 0) after(nodes[step.inv()]) else before?.invoke(nodes[step])
        }
    }

    private fun record(node: ASTNode) {
        val index = nodes.size
        val visited = node.psi != null
        if (visited) {
            nodes += node
            add(index)
        }
        var child = node.firstChildNode
        while (child != null) {
            record(child)
            child = child.treeNext
        }
        if (visited) add(index.inv())
    }

    private fun add(step: Int) {
        if (size == steps.size) steps = steps.copyOf(size * 2)
        steps[size++] = step
    }

    private companion object {
        const val INITIAL_STEPS = 1024
    }
}

private class Hooks(val before: Boolean, val after: Boolean)

private object VisitHooks : ClassValue<Hooks>() {
    override fun computeValue(type: Class<*>): Hooks =
        Hooks(overrides(type, "beforeVisitChildNodes"), overrides(type, "afterVisitChildNodes"))

    private fun overrides(type: Class<*>, name: String): Boolean =
        try {
            !type.getMethod(name, ASTNode::class.java).declaringClass.isAssignableFrom(StandardRule::class.java)
        } catch (_: NoSuchMethodException) {
            true
        }
}
