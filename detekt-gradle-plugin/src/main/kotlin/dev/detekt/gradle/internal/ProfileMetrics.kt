package dev.detekt.gradle.internal

import dev.detekt.gradle.invoke.ProfileRun
import java.io.File
import java.util.Locale

private const val COLUMNS = 4
private const val WALL_MILLIS = "wall ms"
private const val CPU_MILLIS = "cpu ms"

internal data class ProfileMetric(val kind: String, val name: String, val metric: String, val value: String) {

    val isTiming: Boolean
        get() = when (kind) {
            "run" -> metric == WALL_MILLIS || metric == CPU_MILLIS
            "stage" -> metric == WALL_MILLIS
            "rule" -> metric == "summed ms"
            else -> false
        }
}

internal class CompletedRun(val number: Int, val run: ProfileRun, private val invokedAt: Long) {

    val metrics: List<ProfileMetric> by lazy {
        val recorded = readMetrics(File(run.output.parentFile, "${run.output.nameWithoutExtension}.tsv"))
        recorded + listOfNotNull(startup(recorded))
    }

    val sessions: String
        get() = metrics.engine("sessions").orEmpty()

    val variant: String
        get() = if (metrics.engine("classpath validation") == "off") "$sessions, classpath validation off" else sessions

    val isWarm: Boolean
        get() = (metrics.engine("earlier runs in class loader")?.toIntOrNull() ?: 0) > 0

    val startupMillis: String?
        get() = metrics.firstOrNull { it.kind == "run" && it.name == "startup" }?.value

    private fun startup(recorded: List<ProfileMetric>): ProfileMetric? =
        recorded.engine("start epoch ms")?.toLongOrNull()?.let { startedAt ->
            ProfileMetric("run", "startup", WALL_MILLIS, (startedAt - invokedAt).coerceAtLeast(0L).toString())
        }
}

internal fun metricsTable(completed: List<CompletedRun>): String =
    buildString {
        appendLine(listOf("run", "sessions", "warm", "kind", "name", "metric", "value").joinToString("\t"))
        completed.forEach { run ->
            run.metrics.forEach { metric ->
                val cells = listOf(run.number.toString(), run.sessions, run.isWarm.toString()) +
                    listOf(metric.kind, metric.name, metric.metric, metric.value)
                appendLine(cells.joinToString("\t"))
            }
        }
    }

internal fun StringBuilder.appendSpread(completed: List<CompletedRun>) {
    completed.filter { it.isWarm }.groupBy { it.variant }.filterValues { it.size > 1 }.forEach { (variant, runs) ->
        val timings = runs.flatMap { it.metrics }
            .filter { it.isTiming }
            .groupBy({ it.kind to it.name }, { it.value.toDouble() })
            .map { (key, values) -> Spread(key.first, key.second, values.sorted()) }
        val (rules, engine) = timings.partition { it.kind == "rule" }
        appendLine()
        appendLine("## Spread over ${runs.size} warm runs, sessions: $variant")
        appendLine()
        appendLine("Warm: the class loader had already served a run. Rule times are summed over all threads.")
        appendLine()
        appendLine("| kind | name | min ms | median ms | max ms |")
        appendLine("| --- | --- | --- | --- | --- |")
        (engine + rules.sortedByDescending { it.median }).forEach { appendLine(it.toRow()) }
    }
}

private class Spread(val kind: String, private val name: String, private val sorted: List<Double>) {

    val median: Double = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2

    fun toRow(): String =
        listOf(kind, name, format(sorted.first()), format(median), format(sorted.last()))
            .joinToString(" | ", "| ", " |")

    private fun format(value: Double): String = "%.1f".format(Locale.ROOT, value)
}

private fun List<ProfileMetric>.engine(metric: String): String? =
    firstOrNull { it.kind == "run" && it.name == "engine" && it.metric == metric }?.value

private fun readMetrics(file: File): List<ProfileMetric> =
    if (file.exists()) {
        file.readLines()
            .drop(1)
            .map { it.split("\t") }
            .filter { it.size == COLUMNS }
            .map { (kind, name, metric, value) -> ProfileMetric(kind, name, metric, value) }
    } else {
        emptyList()
    }
