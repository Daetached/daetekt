package dev.detekt.gradle.internal

import dev.detekt.detekt_gradle_plugin.BuildConfig
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.plugin.KotlinBasePlugin

/** Knows which Kotlin versions have their own detekt engine and picks the one that fits a project. */
internal class EngineVersions(private val releases: List<String> = BuildConfig.KOTLIN_RELEASES.split(',')) {

    fun engineFor(toolVersion: String, kotlinVersion: String?): String {
        if (MARKER in toolVersion) return toolVersion
        val snapshot = if (toolVersion.endsWith(SNAPSHOT)) SNAPSHOT else ""
        return toolVersion.removeSuffix(SNAPSHOT) + MARKER + releaseFor(kotlinVersion).substringBefore('-') + snapshot
    }

    fun kotlinOf(engineVersion: String): String {
        val number = engineVersion.removeSuffix(SNAPSHOT).substringAfter(MARKER)
        return releases.find { it.substringBefore('-') == number } ?: number
    }

    private fun releaseFor(kotlinVersion: String?): String {
        val wanted = kotlinVersion?.let(::numberOf) ?: return releases.lastOrNull { '-' !in it } ?: releases.last()
        return releases.find { release -> numberOf(release)?.let { it >= wanted } == true } ?: releases.last()
    }

    private fun numberOf(version: String): KotlinVersion? {
        val parts = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
        return if (parts.size >= 2) KotlinVersion(parts[0], parts[1], parts.getOrElse(2) { 0 }) else null
    }

    private companion object {
        const val MARKER = "-dae."
        const val SNAPSHOT = "-SNAPSHOT"
    }
}

internal val Project.kotlinPluginVersion: String?
    get() = plugins.withType(KotlinBasePlugin::class.java).firstOrNull()?.pluginVersion

internal fun Project.engineVersion(extension: DetektExtension): String =
    EngineVersions().engineFor(extension.toolVersion.get(), kotlinPluginVersion)
