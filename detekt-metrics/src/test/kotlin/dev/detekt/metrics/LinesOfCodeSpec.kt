package dev.detekt.metrics

import dev.detekt.api.internal.SubtreeIndex
import dev.detekt.test.utils.compileContentForTest
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.jupiter.api.Test

class LinesOfCodeSpec {

    private val file = compileContentForTest(
        """
            class Sample { fun first() = 1; fun second() {

                    val text = ${"\"\"\""}
                        raw

                        text
                    ${"\"\"\""}; println(text)
                }

                fun third() {
                }
            }
        """.trimIndent()
    )

    @Test
    fun `counts the lines with code and skips blank lines outside of strings`() {
        assertThat(file.linesOfCode()).isEqualTo(10)
        assertThat(functionLines()).containsExactly("first" to 1, "second" to 7, "third" to 2)
    }

    @Test
    fun `counts the same lines while a file is being analyzed`() {
        val expected = functionLines()

        SubtreeIndex.use(file) {
            assertThat(file.linesOfCode()).isEqualTo(10)
            assertThat(functionLines()).isEqualTo(expected)
        }
    }

    private fun functionLines(): List<Pair<String?, Int>> =
        file.collectDescendantsOfType<KtNamedFunction>().map { it.name to it.linesOfCode() }
}
