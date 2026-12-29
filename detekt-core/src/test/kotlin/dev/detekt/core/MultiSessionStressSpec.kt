package dev.detekt.core

import dev.detekt.api.Config
import dev.detekt.api.Issue
import dev.detekt.api.Rule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.RepeatedTest
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@Tag("stress")
@EnabledIfSystemProperty(named = "detekt.stress", matches = "true")
class MultiSessionStressSpec {

    private val libraries = classpathJars("kotlin-stdlib", "assertj-core", "junit-jupiter-api")

    @RepeatedTest(REPETITIONS)
    fun `several sessions match one session on jdk classes and a multi jar classpath`(@TempDir dir: Path) {
        writeJavaInteropFixture(dir, FILE_COUNT)
        writeRuleConfig(dir, "ResolvedCallRule")

        val single = runMultiSessionAnalysis(dir, 1, listOf(::ResolvedCallRule), libraries = libraries)
        val multi = withSeparateSessions {
            runMultiSessionAnalysis(dir, SESSIONS, listOf(::ResolvedCallRule), libraries = libraries)
        }

        assertThat(single.error).isNull()
        assertThat(multi.error).isNull()
        val expected = single.container?.issues.orEmpty()
        assertThat(expected.map(Issue::message)).contains(
            "resolved=fixture.Shared.value",
            "resolved=java.lang.StringBuilder.append",
            "resolved=org.assertj.core.api.Assertions.assertThat",
            "resolved=org.junit.jupiter.api.Assertions.assertTrue",
        )
        assertThat(multi.container?.issues).isEqualTo(expected)
    }

    @RepeatedTest(REPETITIONS)
    fun `threads that share one session match one thread`(@TempDir dir: Path) {
        writeJavaInteropFixture(dir, FILE_COUNT)
        writeRuleConfig(dir, "ResolvedCallRule", "ProjectProbeRule")
        val probe = ProjectProbe(1)
        val rules: List<(Config) -> Rule> = listOf(::ResolvedCallRule, { config -> ProjectProbeRule(config, probe) })
        val single = runMultiSessionAnalysis(dir, 1, listOf(::ResolvedCallRule), libraries = libraries)

        val shared = runMultiSessionAnalysis(dir, SHARING_THREADS, rules, libraries = libraries)

        assertThat(shared.error).isNull()
        assertThat(probe.projects()).hasSize(1)
        assertThat(probe.threads()).hasSizeGreaterThan(1)
        assertThat(shared.container?.issues).isNotEmpty().isEqualTo(single.container?.issues)
    }

    private companion object {
        const val SHARING_THREADS = 12
        const val REPETITIONS = 50
        const val FILE_COUNT = 48
        const val SESSIONS = 4
    }
}
