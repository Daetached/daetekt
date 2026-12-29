package dev.detekt.core.cache

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes

class ClassFactsSpec {

    private val bytes = checkNotNull(ClassFactsSample::class.java.getResourceAsStream("ClassFactsSample.class"))
        .use { it.readBytes() }

    @Test
    fun `reads the source file and the names other code can use`() {
        val facts = classFactsOf(bytes)

        assertThat(facts.sourceKey).isEqualTo(SOURCE_KEY)
        assertThat(facts.pieces.keys)
            .contains("ClassFactsSample", "title", "getTitle", "describe")
            .doesNotContain("secret")
        assertThat(facts.pieces.getValue("describe").mentions).contains("Path")
        assertThat(facts.pieces.getValue("describe").supers).contains("Comparable")
    }

    @Test
    fun `keeps no declarations of a class that is compiled from an analyzed source file`(@TempDir dir: Path) {
        dir.resolve("dev").createDirectories().resolve("ClassFactsSample.class").writeBytes(bytes)
        val directories = listOf(dir.toFile())

        val compiled = scanClasses(directories, emptyMap(), setOf(SOURCE_KEY))
        val generated = scanClasses(directories, compiled, emptySet())

        assertThat(compiled.values.single().pieces).isNull()
        assertThat(generated.values.single().pieces).containsKey("describe")
        assertThat(scanClasses(directories, generated, emptySet()).values.single())
            .isSameAs(generated.values.single())
    }

    private companion object {
        const val SOURCE_KEY = "dev/detekt/core/cache/ClassFactsSpec.kt"
    }
}

internal class ClassFactsSample(val title: String) : Comparable<ClassFactsSample> {
    private val secret = title.length

    fun describe(path: Path): String = "$path$secret"

    override fun compareTo(other: ClassFactsSample): Int = secret - other.secret
}
