package dev.detekt.core.tooling

import dev.detekt.detekt_core.BuildConfig
import dev.detekt.tooling.api.Detekt
import dev.detekt.tooling.api.DetektProvider
import dev.detekt.tooling.api.spec.ProcessingSpec
import org.jetbrains.kotlin.config.KotlinCompilerVersion

class DefaultDetektProvider : DetektProvider {

    override fun get(processingSpec: ProcessingSpec): Detekt {
        checkKotlinVersion(KotlinCompilerVersion.VERSION)
        return AnalysisFacade(processingSpec)
    }
}

internal fun checkKotlinVersion(running: String?, needed: String = BuildConfig.KOTLIN_VERSION) {
    check(running == needed) {
        """
            This detekt engine was built for Kotlin $needed but is currently running with $running.
            Use the detekt-cli version for your Kotlin version, or keep other Kotlin versions off the detekt classpath.
        """.trimIndent()
    }
}
