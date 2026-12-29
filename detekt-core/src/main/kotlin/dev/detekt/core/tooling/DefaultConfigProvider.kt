package dev.detekt.core.tooling

import dev.detekt.api.Config
import dev.detekt.core.config.YamlConfig
import dev.detekt.core.settings.ExtensionFacade
import dev.detekt.tooling.api.DefaultConfigurationProvider
import dev.detekt.tooling.api.spec.ExtensionsSpec
import dev.detekt.tooling.api.spec.ProcessingSpec
import dev.detekt.utils.getSafeResourceAsStream
import dev.detekt.utils.openSafeStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

class DefaultConfigProvider : DefaultConfigurationProvider {
    private lateinit var extensionsSpec: ExtensionsSpec

    override fun init(extensionsSpec: ExtensionsSpec) {
        this.extensionsSpec = extensionsSpec
    }

    override fun copy(targetLocation: Path) {
        Files.write(targetLocation, defaultConfigText(extensionsSpec))
    }
}

private class ParsedConfig(val text: ByteArray, val config: Config)

@Volatile
private var lastParsed: ParsedConfig? = null

private fun defaultConfigText(extensionsSpec: ExtensionsSpec): ByteArray {
    val outputStream = ByteArrayOutputStream()

    requireNotNull(DefaultConfigProvider::class.java.getSafeResourceAsStream("/default-detekt-config.yml"))
        .use { it.copyTo(outputStream) }

    ExtensionFacade(extensionsSpec.plugins).use { extensions ->
        extensions.pluginLoader.getSafeResourcesAsStreams("config/config.yml").forEach { inputStream ->
            outputStream.write('\n'.code)
            inputStream.use { it.copyTo(outputStream) }
        }
    }

    return outputStream.toByteArray()
}

private fun ClassLoader.getSafeResourcesAsStreams(name: String): Sequence<InputStream> =
    getResources(name)
        .asSequence()
        .map { it.openSafeStream() }

private fun ExtensionsSpec.getDefaultConfiguration(): Config {
    val text = defaultConfigText(this)
    lastParsed?.takeIf { it.text.contentEquals(text) }?.let { return it.config }
    return YamlConfig.load(text.inputStream().reader()).also { lastParsed = ParsedConfig(text, it) }
}

fun ProcessingSpec.getDefaultConfiguration(): Config = extensionsSpec.getDefaultConfiguration()
