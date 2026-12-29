package dev.detekt.psi

import dev.detekt.test.junit.KotlinAnalysisApiEngineTest
import dev.detekt.test.utils.KotlinAnalysisApiEngine
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds.BASE_KOTLIN_PACKAGE
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.jupiter.api.Test

@KotlinAnalysisApiEngineTest
internal class KtCallExpressionSpec(val analysisApiEngine: KotlinAnalysisApiEngine) {

    private val require = CallableId(BASE_KOTLIN_PACKAGE, Name.identifier("require"))
    private val check = CallableId(BASE_KOTLIN_PACKAGE, Name.identifier("check"))
    private val invoke = CallableId(ClassId.fromString("Action"), Name.identifier("invoke"))

    @Test
    fun `a call is recognized by its name`() {
        val file = analysisApiEngine.compile("fun test() { require(true) }")

        assertThat(file.lastCall().isCalling(require)).isTrue()
        assertThat(file.lastCall().isCalling(check)).isFalse()
    }

    @Test
    fun `a call with backticks is recognized`() {
        val file = analysisApiEngine.compile("fun test() { `require`(true) }")

        assertThat(file.lastCall().isCalling(require)).isTrue()
    }

    @Test
    fun `a function with the same name in another package is not recognized`() {
        val file = analysisApiEngine.compile(
            """
                fun require(value: Int) = value
                fun test() { require(1) }
            """.trimIndent()
        )

        assertThat(file.lastCall().isCalling(require)).isFalse()
    }

    @Test
    fun `a call through an import alias is recognized`() {
        val file = analysisApiEngine.compile(
            """
                import kotlin.require as demand

                fun test() { demand(true) }
            """.trimIndent()
        )

        assertThat(file.lastCall().isCalling(require)).isTrue()
        assertThat(file.lastCall().isCalling(check)).isFalse()
    }

    @Test
    fun `an implicit invoke call is recognized`() {
        val file = analysisApiEngine.compile(
            """
                class Action { operator fun invoke() = 1 }
                fun test(action: Action) { action() }
            """.trimIndent()
        )

        assertThat(file.lastCall().isCalling(invoke)).isTrue()
    }

    private fun KtFile.lastCall(): KtCallExpression = collectDescendantsOfType<KtCallExpression>().last()
}
