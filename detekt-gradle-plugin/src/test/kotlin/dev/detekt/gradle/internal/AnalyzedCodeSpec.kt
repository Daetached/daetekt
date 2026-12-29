package dev.detekt.gradle.internal

import dev.detekt.detekt_gradle_plugin.BuildConfig
import dev.detekt.gradle.extensions.CompiledCode
import org.assertj.core.api.Assertions.assertThat
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AnalyzedCodeSpec {

    @TempDir
    private lateinit var dir: File

    private val source get() = dir.resolve("Code.kt")
    private val library get() = dir.resolve("library.jar")
    private val classes get() = dir.resolve("classes").apply { mkdirs() }

    @Test
    fun `finds no difference when an earlier step compiled the same code`() {
        assertThat(analyzed().differenceFrom(compiled())).isNull()
    }

    @Test
    fun `accepts fewer sources than were compiled and sources of another language`() {
        val java = dir.resolve("Code.java")

        assertThat(analyzed(sources = setOf(java)).differenceFrom(compiled())).isNull()
    }

    @Test
    fun `needs classes that exist`() {
        val compiled = compiled { this.classes.setFrom(dir.resolve("missing")) }

        assertThat(analyzed().differenceFrom(compiled)).contains("no earlier step")
    }

    @Test
    fun `does not accept a source that was not compiled`() {
        val sources = setOf(source, dir.resolve("Other.kt"))

        assertThat(analyzed(sources = sources).differenceFrom(compiled())).contains("not compiled before")
    }

    @Test
    fun `does not accept a missing or an additional library`() {
        val more = setOf(library, classes, dir.resolve("other.jar"))

        assertThat(analyzed(libraries = setOf(classes)).differenceFrom(compiled())).contains("another classpath")
        assertThat(analyzed(libraries = more).differenceFrom(compiled())).contains("another classpath")
    }

    @Test
    fun `does not accept other compiler settings`() {
        assertThat(analyzed(languageVersion = "2.1").differenceFrom(compiled())).contains("other compiler settings")
    }

    @Test
    fun `does not accept a compiler that is unknown or newer than the one of detekt`() {
        val unknown = compiled { kotlinVersion.set(null as String?) }
        val newer = compiled { kotlinVersion.set("99.0.0") }

        assertThat(analyzed().differenceFrom(unknown)).contains("compiled with Kotlin null")
        assertThat(analyzed().differenceFrom(newer)).contains("compiled with Kotlin 99.0.0")
    }

    @Test
    fun `compares Kotlin versions without the patch and the suffix`() {
        assertThat(canRead("2.5.20", detektUses = "2.5.0")).isTrue()
        assertThat(canRead("2.4.10", detektUses = "2.5.20-Beta1")).isTrue()
        assertThat(canRead("2.6.0-RC", detektUses = "2.5.20")).isFalse()
        assertThat(canRead("unknown", detektUses = "2.5.20")).isFalse()
    }

    private fun analyzed(
        sources: Set<File> = setOf(source),
        libraries: Set<File> = setOf(library, classes),
        languageVersion: String? = null,
    ) = AnalyzedCode(sources, libraries, languageVersion, apiVersion = null, freeCompilerArgs = emptyList())

    private fun compiled(change: CompiledCode.() -> Unit = {}): CompiledCode =
        ProjectBuilder.builder().withProjectDir(dir).build().objects.newInstance(CompiledCode::class.java).also {
            it.sources.from(source, dir.resolve("Generated.kt"))
            it.libraries.from(library)
            it.classes.from(classes)
            it.kotlinVersion.set(BuildConfig.KOTLIN_IMPLEMENTATION_VERSION)
            it.change()
        }
}
