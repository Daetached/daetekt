package dev.detekt.core.util

import dev.detekt.core.MULTI_SESSION_RULE_SET
import dev.detekt.core.MultiSessionRuleSetProvider
import dev.detekt.core.ResolvedCallRule
import dev.detekt.core.stdlibClasspath
import dev.detekt.core.tooling.AnalysisFacade
import dev.detekt.core.tooling.Lifecycle
import dev.detekt.core.writeRuleConfig
import dev.detekt.core.writeSharedCallFixture
import dev.detekt.test.utils.StringPrintStream
import dev.detekt.tooling.api.AnalysisMode
import dev.detekt.tooling.api.spec.ProcessingSpec
import dev.detekt.tooling.api.spec.RulesSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

class ProfilerSpec {

    @AfterEach
    fun forgetHeapProperty() {
        System.clearProperty(HEAP_PROPERTY)
    }

    @Test
    fun `a disabled profiler only runs the blocks`() {
        val profiler = Profiler.disabled

        assertThat(profiler.stage("Stage") { profiler.worker { profiler.rule("rule") { 1 } } }).isEqualTo(1)
        assertThat(profiler.report()).isNull()
    }

    @Test
    fun `a profiled run says where time and memory go and leaves no heap dump behind`(@TempDir dir: Path) {
        System.setProperty(HEAP_PROPERTY, "true")
        writeSharedCallFixture(dir, FILE_COUNT)
        writeRuleConfig(dir, "ResolvedCallRule")
        val profile = dir.resolve("out/profile.md")
        val console = StringPrintStream()
        val spec = ProcessingSpec {
            project {
                basePath = dir
                inputPaths = listOf(dir.resolve("src"))
                analysisMode = AnalysisMode.Full
            }
            compiler { classpath = stdlibClasspath }
            config {
                shouldValidateBeforeAnalysis = false
                configPaths = listOf(dir.resolve("config.yml"))
            }
            rules { failurePolicy = RulesSpec.FailurePolicy.NeverFail }
            logging { outputChannel = console }
            execution {
                analysisSessions = 2
                profileOutput = profile
            }
        }

        val result = AnalysisFacade(spec).runAnalysis { settings ->
            Lifecycle(
                settings.config,
                settings,
                processorsProvider = { emptyList() },
                ruleSetsProvider = { listOf(MultiSessionRuleSetProvider(listOf(::ResolvedCallRule))) },
            )
        }

        assertThat(result.error).isNull()
        assertThat(profile.readText())
            .contains("${FILE_COUNT + 1} files on 2 threads, $FILE_COUNT issues before the baseline, checksum ")
            .contains("| Analyzer |", "| CloseSettings |", "| $MULTI_SESSION_RULE_SET:ResolvedCallRule |")
            .contains("## Memory held, by part", "| syntax trees |")
            .contains("detekt threads were alive for ")
        assertThat(console.toString()).contains(" MB held at the end of the analysis")
        assertThat(dir.resolve("out/profile.jfr").exists()).isTrue()
        assertThat(dir.resolve("out/profile.hprof").exists()).isFalse()
    }

    private companion object {
        const val FILE_COUNT = 8
    }
}
