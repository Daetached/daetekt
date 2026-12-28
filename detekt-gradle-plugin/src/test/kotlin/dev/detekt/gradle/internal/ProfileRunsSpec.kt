package dev.detekt.gradle.internal

import dev.detekt.gradle.invoke.ProfileRun
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ProfileRunsSpec {

    @Test
    fun `no property and false mean no profiling`(@TempDir dir: File) {
        assertThat(ProfileRuns.parse(null, dir, "detektMain")).isNull()
        assertThat(ProfileRuns.parse("false", dir, "detektMain")).isNull()
    }

    @Test
    fun `true keeps the configured session count`() {
        val run = ProfileRun(null, File("profile.md"))

        val arguments = run.applyTo(listOf("--analysis-sessions", "2", "--debug"))

        assertThat(arguments)
            .containsExactly("--profile", File("profile.md").absolutePath, "--analysis-sessions", "2", "--debug")
    }

    @Test
    fun `a session count replaces the configured one`() {
        val run = ProfileRun(4, File("profile.md"))

        val arguments = run.applyTo(listOf("--debug", "--analysis-sessions", "2", "-no-stdlib"))

        assertThat(arguments).containsExactly(
            "--analysis-sessions",
            "4",
            "--profile",
            File("profile.md").absolutePath,
            "--debug",
            "-no-stdlib",
        )
    }

    @Test
    fun `every listed count runs once and the summary has one row per run`(@TempDir dir: File) {
        val runs = checkNotNull(ProfileRuns.parse("1, 4,1", dir, "detektMain"))
        val seen = mutableListOf<Pair<List<String>, Boolean>>()

        runs.execute(listOf("--debug"), ignoreFailures = false) { arguments, ignoreFailures ->
            seen += arguments to ignoreFailures
            val sessions = arguments[arguments.indexOf("--analysis-sessions") + 1]
            File(arguments[arguments.indexOf("--profile") + 1]).writeText(
                """
                    # detekt profile

                    <!-- summary: sessions=$sessions;total s=1.00 -->

                """.trimIndent()
            )
        }

        assertThat(seen.map { it.second }).containsExactly(true, true, false)
        assertThat(seen.map { it.first[1] }).containsExactly("1", "4", "1")
        assertThat(runs.summary.readLines().filter { it.startsWith("| ") }).containsExactly(
            "| run | sessions | total s | profile |",
            "| --- | --- | --- | --- |",
            "| 1 | 1 | 1.00 | detektMain-run1-sessions-1.md |",
            "| 2 | 4 | 1.00 | detektMain-run2-sessions-4.md |",
            "| 3 | 1 | 1.00 | detektMain-run3-sessions-1.md |",
        )
    }

    @Test
    fun `the spread covers warm runs only and the metrics of every run are kept`(@TempDir dir: File) {
        val runs = checkNotNull(ProfileRuns.parse("1,1,1", dir, "detektMain"))
        val ruleMillis = listOf("900.0", "20.0", "40.0")
        var earlierRuns = 0

        runs.execute(emptyList(), ignoreFailures = false) { arguments, _ ->
            val profile = File(arguments[arguments.indexOf("--profile") + 1])
            profile.writeText("<!-- summary: sessions=1 -->\n")
            File(dir, "${profile.nameWithoutExtension}.tsv").writeText(
                listOf(
                    "kind|name|metric|value",
                    "run|engine|start epoch ms|${System.currentTimeMillis()}",
                    "run|engine|sessions|1",
                    "run|engine|earlier runs in class loader|$earlierRuns",
                    "rule|repo:Pattern|summed ms|${ruleMillis[earlierRuns]}",
                    "rule|repo:Pattern|calls|7",
                ).joinToString("\n").replace("|", "\t")
            )
            earlierRuns++
        }

        assertThat(runs.summary.readText())
            .contains("| run | sessions | startup ms | profile |")
            .contains("## Spread over 2 warm runs, sessions: 1")
            .contains("| rule | repo:Pattern | 20.0 | 30.0 | 40.0 |")
        assertThat(File(dir, "detektMain-summary.tsv").readLines().map { it.replace("\t", "|") })
            .contains(
                "1|1|false|rule|repo:Pattern|summed ms|900.0",
                "3|1|true|rule|repo:Pattern|calls|7",
            )
    }

    @Test
    fun `a run without validation gets the flag once and its own label`(@TempDir dir: File) {
        val runs = checkNotNull(ProfileRuns.parse("2:novalidate", dir, "detektMain"))
        val seen = mutableListOf<String>()

        runs.execute(listOf("--skip-classpath-validation", "--debug"), ignoreFailures = false) { arguments, _ ->
            seen += arguments
        }

        assertThat(seen).containsExactly(
            "--analysis-sessions",
            "2",
            "--profile",
            File(dir, "detektMain-run1-sessions-2-novalidate.md").absolutePath,
            "--skip-classpath-validation",
            "--debug",
        )
    }

    @Test
    fun `runs with and without validation stay in their own columns and spreads`(@TempDir dir: File) {
        val runs = checkNotNull(ProfileRuns.parse("1:novalidate,1,1:novalidate,1", dir, "detektMain"))

        runs.execute(emptyList(), ignoreFailures = false) { arguments, _ ->
            val profile = File(arguments[arguments.indexOf("--profile") + 1])
            val validates = "--skip-classpath-validation" !in arguments
            val validation = if (validates) "ValidateClasspath s=2.00;" else ""
            profile.writeText("<!-- summary: sessions=1;${validation}Analyzer s=3.00 -->\n")
            File(dir, "${profile.nameWithoutExtension}.tsv").writeText(
                listOf(
                    "kind|name|metric|value",
                    "run|engine|sessions|1",
                    "run|engine|earlier runs in class loader|1",
                    "run|engine|classpath validation|${if (validates) "on" else "off"}",
                    "run|workers|cpu ms|${if (validates) "50.0" else "40.0"}",
                ).joinToString("\n").replace("|", "\t")
            )
        }

        assertThat(runs.summary.readLines())
            .contains(
                "| run | sessions | ValidateClasspath s | Analyzer s | profile |",
                "| 1 | 1 |  | 3.00 | detektMain-run1-sessions-1-novalidate.md |",
                "| 2 | 1 | 2.00 | 3.00 | detektMain-run2-sessions-1.md |",
                "## Spread over 2 warm runs, sessions: 1",
                "## Spread over 2 warm runs, sessions: 1, classpath validation off",
                "| run | workers | 50.0 | 50.0 | 50.0 |",
                "| run | workers | 40.0 | 40.0 | 40.0 |",
            )
    }

    @Test
    fun `false does not request a profile`() {
        assertThat(ProfileRuns.isRequested(null)).isFalse()
        assertThat(ProfileRuns.isRequested(" false ")).isFalse()
        assertThat(ProfileRuns.isRequested("true")).isTrue()
        assertThat(ProfileRuns.isRequested("4,8")).isTrue()
    }

    @Test
    fun `output of earlier profiles of the same task is removed before the runs`(@TempDir dir: File) {
        val stale = File(dir, "detektMain-run5-sessions-8.jfr").apply { writeText("old") }
        val other = File(dir, "detektTest-run1-sessions-4.md").apply { writeText("other task") }
        val runs = checkNotNull(ProfileRuns.parse("2", dir, "detektMain"))

        runs.execute(emptyList(), ignoreFailures = false) { _, _ -> }

        assertThat(stale).doesNotExist()
        assertThat(other).exists()
    }

    @Test
    fun `a value that is not a session count is rejected`(@TempDir dir: File) {
        assertThatIllegalArgumentException().isThrownBy { ProfileRuns.parse("1,x", dir, "detektMain") }
        assertThatIllegalArgumentException().isThrownBy { ProfileRuns.parse("0", dir, "detektMain") }
        assertThatIllegalArgumentException().isThrownBy { ProfileRuns.parse("1:fast", dir, "detektMain") }
    }
}
