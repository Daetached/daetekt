package dev.detekt.core.tooling

import dev.detekt.core.createNullLoggingSpec
import dev.detekt.report.html.HtmlOutputReport
import dev.detekt.tooling.api.UnexpectedError
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectory
import kotlin.io.path.writeText

class AnalysisFacadeSpec {

    @Test
    fun `a report that cannot be written is an error`(@TempDir dir: Path) {
        val source = dir.resolve("Test.kt").apply { writeText("class Test\n") }
        val directoryInPlaceOfReport = dir.resolve("report.html").createDirectory()
        val spec = createNullLoggingSpec {
            project {
                basePath = dir
                inputPaths = listOf(source)
            }
            reports { report { HtmlOutputReport().id to directoryInPlaceOfReport } }
        }

        val result = AnalysisFacade(spec).runAnalysis { settings ->
            Lifecycle(
                settings.config,
                settings,
                processorsProvider = { emptyList() },
                ruleSetsProvider = { emptyList() },
            )
        }

        assertThat(result.error).isInstanceOf(UnexpectedError::class.java)
    }
}
