package dev.detekt.core.tooling

import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.jetbrains.kotlin.config.KotlinCompilerVersion
import org.junit.jupiter.api.Test

class DefaultDetektProviderSpec {

    @Test
    fun `accepts the Kotlin version it was built for`() {
        assertThatCode { checkKotlinVersion(KotlinCompilerVersion.VERSION) }.doesNotThrowAnyException()
    }

    @Test
    fun `refuses to run with another Kotlin version`() {
        assertThatIllegalStateException()
            .isThrownBy { checkKotlinVersion("2.4.0", needed = "2.5.0") }
            .withMessageContaining("built for Kotlin 2.5.0 but is currently running with 2.4.0")
    }
}
