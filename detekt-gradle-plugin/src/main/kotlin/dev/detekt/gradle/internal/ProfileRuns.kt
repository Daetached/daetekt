package dev.detekt.gradle.internal

import dev.detekt.gradle.invoke.ProfileRun
import java.io.File
import java.io.FileFilter

internal class ProfileRuns(private val runs: List<ProfileRun>, val summary: File) {

    var console: List<String> = emptyList()
        private set

    fun execute(arguments: List<String>, ignoreFailures: Boolean, invoke: (List<String>, Boolean) -> Unit) {
        val completed = mutableListOf<CompletedRun>()
        clearEarlierOutput()
        try {
            runs.forEachIndexed { index, run ->
                completed += CompletedRun(index + 1, run, System.currentTimeMillis())
                invoke(run.applyTo(arguments), ignoreFailures || index < runs.lastIndex)
            }
        } finally {
            writeSummary(completed)
        }
    }

    private fun clearEarlierOutput() {
        val runPrefix = summary.name.removeSuffix(SUMMARY_FILE_SUFFIX) + "-run"
        summary.parentFile.listFiles(FileFilter { it.isFile && it.name.startsWith(runPrefix) })
            ?.forEach { it.delete() }
    }

    private fun writeSummary(completed: List<CompletedRun>) {
        val hasStartup = completed.any { it.startupMillis != null }
        val rows = completed.mapNotNull { run ->
            val line = run.run.output.takeIf { it.exists() }?.useLines { lines ->
                lines.firstOrNull { it.startsWith(SUMMARY_PREFIX) }
            }
            val startup = listOf(STARTUP_KEY to run.startupMillis.orEmpty()).filter { hasStartup }
            line?.removePrefix(SUMMARY_PREFIX)?.removeSuffix(SUMMARY_SUFFIX)?.split(";")?.map { entry ->
                entry.substringBefore("=") to entry.substringAfter("=")
            }?.let { run to it + startup }
        }
        console = rows.map { (_, values) ->
            values.filter { it.first in CONSOLE_KEYS }.joinToString("  ") { "${it.first}=${it.second}" }
        }
        val headers = rows.map { (_, values) -> values.map { it.first } }
            .sortedByDescending { it.size }
            .flatten()
            .distinct()
        val text = buildString {
            appendLine("# detekt profile summary")
            appendLine()
            appendLine("Runs are listed in execution order. All runs share one JVM, so later runs start warmer.")
            appendLine()
            appendLine((listOf("run") + headers + "profile").joinToString(" | ", "| ", " |"))
            appendLine((listOf("run") + headers + "profile").joinToString(" | ", "| ", " |") { "---" })
            rows.forEach { (run, values) ->
                val byHeader = values.toMap()
                val recorded = headers.map { byHeader[it].orEmpty() }
                val cells = listOf(run.number.toString()) + recorded + run.run.output.name
                appendLine(cells.joinToString(" | ", "| ", " |"))
            }
            appendSpread(completed)
        }
        summary.parentFile.mkdirs()
        summary.writeText(text)
        File(summary.parentFile, "${summary.nameWithoutExtension}.tsv").writeText(metricsTable(completed))
    }

    companion object {
        const val PROFILE_PROPERTY = "detekt.profile"
        private const val SUMMARY_PREFIX = "<!-- summary: "
        private const val SUMMARY_SUFFIX = " -->"
        private const val SUMMARY_FILE_SUFFIX = "-summary.md"
        private const val STARTUP_KEY = "startup ms"
        private val CONSOLE_KEYS = setOf(
            "sessions",
            "total s",
            "CreateSettings s",
            "Parsing s",
            "ValidateClasspath s",
            "Analyzer s",
            "GC s",
            "heap pool peaks MB",
            "earlier runs in class loader",
            "worker CPU s",
            "classpath validation",
            "issues before baseline",
            "issues checksum",
            "reference walk ms",
            "cores busy with other processes",
            "least free memory MB",
            STARTUP_KEY,
        )
        private const val SKIP_VALIDATION_SUFFIX = ":novalidate"

        fun isRequested(value: String?): Boolean = value != null && value.trim() != "false"

        fun parse(value: String?, directory: File, taskName: String): ProfileRuns? {
            val trimmed = value?.trim()
            if (trimmed == null || !isRequested(value)) return null
            val runs = if (trimmed.isEmpty() || trimmed == "true") {
                listOf(ProfileRun(null, File(directory, "$taskName-run1-configured.md")))
            } else {
                trimmed.split(",").mapIndexed { index, part ->
                    parseRun(part.trim(), File(directory, "$taskName-run${index + 1}"))
                }
            }
            return ProfileRuns(runs, File(directory, "$taskName$SUMMARY_FILE_SUFFIX"))
        }

        private fun parseRun(entry: String, prefix: File): ProfileRun {
            val count = entry.removeSuffix(SKIP_VALIDATION_SUFFIX).toIntOrNull()
            require(count != null && count >= 1) {
                "$PROFILE_PROPERTY must be 'true' or a comma separated list of session counts, " +
                    "each optionally followed by '$SKIP_VALIDATION_SUFFIX', but contained '$entry'."
            }
            val skipValidation = entry.endsWith(SKIP_VALIDATION_SUFFIX)
            val label = if (skipValidation) "sessions-$count-novalidate" else "sessions-$count"
            return ProfileRun(count, File("$prefix-$label.md"), skipValidation)
        }
    }
}
