package dev.detekt.core.util

import dev.detekt.api.Config
import dev.detekt.api.Detektion
import dev.detekt.api.FileProcessListener
import dev.detekt.api.Rule
import dev.detekt.core.ResolvedCallRule
import dev.detekt.core.runMultiSessionAnalysis
import dev.detekt.core.writeRuleConfig
import dev.detekt.core.writeSharedCallFixture
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.psi.KtFile
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.nio.file.Path

class ProgressFileSpec {

    @Test
    fun `a phase replaces the longer line before it`(@TempDir dir: File) {
        val file = dir.resolve("progress.txt")
        val progress = ProgressFile(file)

        progress.phase("ValidateClasspath")
        progress.files(1)
        progress.fileDone("VeryLongFileName.kt")
        assertThat(file).hasContent("ValidateClasspath 1/1 VeryLongFileName.kt")

        progress.phase("Done")
        assertThat(file).hasContent("Done")
    }

    @Test
    fun `file counts are limited but the last file is always written`(@TempDir dir: File) {
        val file = dir.resolve("progress.txt")
        val progress = ProgressFile(file)

        progress.phase("Analyzer")
        progress.files(3)
        progress.fileDone("A.kt")
        assertThat(file).hasContent("Analyzer")
        progress.fileDone("B.kt")
        progress.fileDone("C.kt")
        assertThat(file).hasContent("Analyzer 3/3 C.kt")
    }

    @Test
    fun `a file that cannot be written does not fail`(@TempDir dir: File) {
        val progress = ProgressFile(dir)

        progress.phase("Analyzer")

        assertThat(dir).isDirectory()
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 3])
    fun `a run counts every file and ends with done`(sessions: Int, @TempDir dir: Path) {
        val file = dir.resolve("progress.txt").toFile()
        writeSharedCallFixture(dir, FILE_COUNT)
        writeRuleConfig(dir, "ResolvedCallRule")
        val rules: List<(Config) -> Rule> = listOf(::ResolvedCallRule)
        val listener = ProgressAtFinish(file)

        System.setProperty(ProgressFile.FILE_PROPERTY, file.path)
        try {
            assertThat(runMultiSessionAnalysis(dir, sessions, rules, listOf(listener)).error).isNull()
        } finally {
            System.clearProperty(ProgressFile.FILE_PROPERTY)
        }

        assertThat(listener.atStart).isEqualTo("Analyzer")
        assertThat(listener.atFinish).startsWith("Analyzer ${FILE_COUNT + 1}/${FILE_COUNT + 1} ")
        assertThat(file).hasContent("Done")
    }

    private class ProgressAtFinish(private val file: File) : FileProcessListener {
        override val id: String = "ProgressAtFinish"

        var atStart = ""
        var atFinish = ""

        override fun onStart(files: List<KtFile>) {
            atStart = file.readText()
        }

        override fun onFinish(files: List<KtFile>, result: Detektion): Detektion {
            atFinish = file.readText()
            return result
        }
    }

    private companion object {
        const val FILE_COUNT = 5
    }
}
