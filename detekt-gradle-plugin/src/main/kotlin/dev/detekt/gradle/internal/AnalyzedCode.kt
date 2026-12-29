package dev.detekt.gradle.internal

import dev.detekt.detekt_gradle_plugin.BuildConfig
import dev.detekt.gradle.extensions.CompiledCode
import java.io.File

/** What a detekt task is about to analyze, for comparison with the code that an earlier step compiled. */
internal class AnalyzedCode(
    private val sources: Set<File>,
    private val libraries: Set<File>,
    private val languageVersion: String?,
    private val apiVersion: String?,
    private val freeCompilerArgs: List<String>,
) {

    fun differenceFrom(compiled: CompiledCode): String? =
        when {
            compiled.classes.none(File::exists) ->
                "no earlier step wrote classes for these sources"

            !canRead(compiled.kotlinVersion.orNull) ->
                "the sources were compiled with Kotlin ${compiled.kotlinVersion.orNull}, " +
                    "but detekt uses ${BuildConfig.KOTLIN_IMPLEMENTATION_VERSION}"

            !compiled.sources.files.containsAll(sources.filter { it.extension in KOTLIN_EXTENSIONS }) ->
                "some of the sources were not compiled before"

            libraries != compiled.libraries.files + compiled.classes.files ->
                "the sources were compiled against another classpath"

            !hasSettingsOf(compiled) ->
                "the sources were compiled with other compiler settings"

            else -> null
        }

    private fun hasSettingsOf(compiled: CompiledCode): Boolean =
        languageVersion == compiled.languageVersion.orNull &&
            apiVersion == compiled.apiVersion.orNull &&
            freeCompilerArgs == compiled.freeCompilerArgs.get()

    private companion object {
        val KOTLIN_EXTENSIONS = setOf("kt", "kts")
    }
}

internal fun canRead(compiledWith: String?, detektUses: String = BuildConfig.KOTLIN_IMPLEMENTATION_VERSION): Boolean {
    val compiled = compiledWith?.let(::languageLevel)
    val known = languageLevel(detektUses)
    return compiled != null && known != null && compiled <= known
}

private fun languageLevel(version: String): KotlinVersion? {
    val (major, minor) = version.split('.').map { it.toIntOrNull() } + listOf(null, null)
    return if (major != null && minor != null) KotlinVersion(major, minor) else null
}
