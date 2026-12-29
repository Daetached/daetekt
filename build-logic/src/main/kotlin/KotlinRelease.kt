import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.provider.Provider
import java.util.Properties

/** A Kotlin version that detekt has its own engine for. */
data class KotlinRelease(val artifact: String) {
    val number: String = artifact.substringBefore('-')
    val node: String = "k${number.replace('.', '-')}"

    fun library(dependency: Provider<MinimalExternalModuleDependency>): Provider<String> =
        dependency.map { "${it.module}:$artifact" }
}

fun Project.kotlinReleases(propertiesFile: String = "gradle.properties"): List<KotlinRelease> {
    val text = providers.fileContents(layout.settingsDirectory.file(propertiesFile)).asText.get()
    val releases = Properties().apply { load(text.reader()) }.getProperty("detekt.kotlinReleases")
    return releases.split(',').map { KotlinRelease(it.trim()) }
}

val Project.moduleName: String
    get() = path.removePrefix(":").substringBefore(':').ifEmpty { name }
