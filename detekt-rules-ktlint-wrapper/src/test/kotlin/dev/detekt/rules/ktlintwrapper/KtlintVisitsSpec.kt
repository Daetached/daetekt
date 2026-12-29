package dev.detekt.rules.ktlintwrapper

import com.intellij.lang.ASTNode
import dev.detekt.test.utils.compileContentForTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class KtlintVisitsSpec {

    private val root = compileContentForTest(
        """
            package visited

            class Sample(private val values: List<Int>) {
                fun total(extra: Int = 0): Int = values.sumOf { it * 2 } + extra
            }
        """.trimIndent()
    ).node

    @Test
    fun `replays the nodes in the order of a recursive walk`() {
        val expected = mutableListOf<Pair<String, ASTNode>>()
        walk(root, expected)

        val actual = mutableListOf<Pair<String, ASTNode>>()
        KtlintVisits(root).replay({ actual += "before" to it }, { actual += "after" to it })

        assertThat(actual).isNotEmpty().containsExactlyElementsOf(expected)
    }

    @Test
    fun `replays one hook without the other`() {
        val expected = mutableListOf<Pair<String, ASTNode>>()
        walk(root, expected)
        val visits = KtlintVisits(root)

        val before = mutableListOf<ASTNode>()
        visits.replay({ before += it }, null)
        val after = mutableListOf<ASTNode>()
        visits.replay(null) { after += it }

        assertThat(before).containsExactlyElementsOf(expected.filter { it.first == "before" }.map { it.second })
        assertThat(after).containsExactlyElementsOf(expected.filter { it.first == "after" }.map { it.second })
    }

    private fun walk(node: ASTNode, target: MutableList<Pair<String, ASTNode>>) {
        target += "before" to node
        node.getChildren(null).forEach { walk(it, target) }
        target += "after" to node
    }
}
