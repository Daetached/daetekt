package dev.detekt.core.cache

import dev.detekt.api.internal.whichDetekt
import dev.detekt.core.ProcessingSettings
import dev.detekt.tooling.api.spec.RulesSpec
import java.io.File
import java.net.URLClassLoader
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.toPath

internal class FileState(val size: Long, val modified: Long, val digest: String)

internal class InputFingerprint(private val known: Map<String, FileState>) {
    private val current = ConcurrentHashMap<String, FileState>()

    val states: Map<String, FileState>
        get() = current

    fun of(settings: ProcessingSettings): String {
        val spec = settings.spec
        val ruleFiles = loadedFrom(settings.pluginLoader).filter { it.exists() }
        val libraries = spec.compilerSpec.classpath.map { it.toFile() }.filter { it.isFile }
        (ruleFiles + libraries).distinct().parallelStream().forEach { stateOf(it) }
        val parts = buildList {
            add(whichDetekt())
            add(System.getProperty("java.version"))
            add(spec.projectSpec.analysisMode)
            add(spec.projectSpec.basePath)
            add(spec.executionSpec.validateClasspath)
            add(spec.rulesSpec.activateAllRules)
            add(describe(spec.rulesSpec.runPolicy))
            add(spec.extensionsSpec.disabledExtensions.sorted())
            add(spec.configSpec.useDefaultConfig)
            add(settings.configUris.map { digestOf(it.toURL().readBytes()) })
            add(spec.compilerSpec.jvmTarget)
            add(spec.compilerSpec.languageVersion)
            add(spec.compilerSpec.apiVersion)
            add(spec.compilerSpec.jdkHome)
            add(spec.compilerSpec.freeCompilerArgs)
            add(ruleFiles.map { "${it.name}:${stateOf(it).digest}" }.sorted())
            add(libraries.map { "${it.name}:${stateOf(it).digest}" })
        }
        return digestOf(parts.joinToString("\n"))
    }

    private fun describe(policy: RulesSpec.RunPolicy): String =
        if (policy is RulesSpec.RunPolicy.RestrictToSingleRule) {
            "${policy.ruleSetId.value}/${policy.ruleId}"
        } else {
            policy.toString()
        }

    private fun stateOf(file: File): FileState =
        current.computeIfAbsent(file.absolutePath) { path ->
            if (file.isDirectory) return@computeIfAbsent FileState(0, 0, listingOf(file))
            val size = file.length()
            val modified = file.lastModified()
            known[path]?.takeIf { it.size == size && it.modified == modified }
                ?: FileState(size, modified, digestOf(file))
        }

    private fun listingOf(directory: File): String =
        digestOf(
            directory.walkTopDown().filter { it.isFile }
                .map { "${it.relativeTo(directory)}:${it.length()}:${it.lastModified()}" }
                .sorted()
                .joinToString("\n")
        )
}

private fun loadedFrom(loader: ClassLoader?): List<File> =
    when (loader) {
        null -> emptyList()

        is URLClassLoader ->
            loader.urLs.filter { it.protocol == "file" }.map { it.toURI().toPath().toFile() } +
                loadedFrom(loader.parent)

        else -> System.getProperty("java.class.path").orEmpty()
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map(::File)
    }
