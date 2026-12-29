package dev.detekt.gradle.invoke

import dev.detekt.gradle.plugin.parseAnalysisSessions
import dev.detekt.gradle.plugin.parseBoolean
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test

class AnalysisSessionsArgumentSpec {
    @Test
    fun `passes the session count when it is above one`() {
        assertThat(AnalysisSessionsArgument(4).toArgument()).containsExactly("--analysis-sessions", "4")
    }

    @Test
    fun `passes nothing for a single session`() {
        assertThat(AnalysisSessionsArgument(1).toArgument()).isEmpty()
    }

    @Test
    fun `rejects fewer than one session`() {
        assertThatIllegalArgumentException()
            .isThrownBy { AnalysisSessionsArgument(0).toArgument() }
            .withMessage("analysisSessions must be at least 1 but was 0.")
    }

    @Test
    fun `passes the skip flag only when classpath validation is off`() {
        assertThat(ValidateClasspathArgument(true).toArgument()).isEmpty()
        assertThat(ValidateClasspathArgument(false).toArgument()).containsExactly("--skip-classpath-validation")
    }

    @Test
    fun `passes plugin properties sorted by name`() {
        val argument = PluginPropertiesArgument(mapOf("b" to "x=y", "a" to "1"))

        assertThat(argument.toArgument()).containsExactly("--plugin-property", "a=1", "--plugin-property", "b=x=y")
        assertThat(PluginPropertiesArgument(emptyMap()).toArgument()).isEmpty()
    }

    @Test
    fun `rejects a plugin property whose name contains the separator`() {
        assertThatIllegalArgumentException().isThrownBy { PluginPropertiesArgument(mapOf("a=b" to "1")).toArgument() }
    }

    @Test
    fun `a boolean Gradle property accepts true and false only`() {
        assertThat(parseBoolean("detekt.property", " false ")).isFalse()
        assertThat(parseBoolean("detekt.property", "TRUE")).isTrue()
        assertThatIllegalArgumentException().isThrownBy { parseBoolean("detekt.property", "off") }
    }

    @Test
    fun `the Gradle property accepts whole numbers from one up`() {
        assertThat(parseAnalysisSessions(" 4 ")).isEqualTo(4)
        assertThatIllegalArgumentException().isThrownBy { parseAnalysisSessions("0") }
        assertThatIllegalArgumentException().isThrownBy { parseAnalysisSessions("four") }
    }
}
