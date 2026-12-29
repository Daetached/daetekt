package dev.detekt.core.util

import java.util.Locale

private const val UNOWNED = "JVM and collections without an owner"

private val HeldMemory.label: String
    get() = if (className.isEmpty()) UNOWNED else className.substringAfterLast('.')

@Suppress("LongParameterList")
internal class ProfileReport(
    wallNanos: Long,
    workerNanos: Long,
    workerWallNanos: Long,
    peakBytes: Long,
    headlines: List<String>,
    private val stages: List<Stage>,
    private val work: RecordedWork,
    private val held: List<HeldMemory>,
    private val rules: Map<String, Long>,
) {
    private val heldBytes: Long = held.sumOf { it.bytes }

    val summary: List<String> = headlines + listOf(
        "${seconds(wallNanos)} s, ${seconds(workerNanos)} s of CPU in detekt threads, " +
            "${seconds(work.bytecodeNanosByStage.values.sum())} s of CPU compiling bytecode, " +
            "${seconds(stages.sumOf { it.gcMillis } * NANOS_PER_MILLI)} s of GC",
        "detekt threads were alive for ${seconds(workerWallNanos)} s in total. ${seconds(workerNanos)} s of it was " +
            "CPU, ${seconds(work.waits.total())} s was waiting. The rest is GC pauses and threads without a free core",
        "${megabytes(peakBytes)} MB peak, ${heldSummary()}",
    )

    fun render(): String =
        buildString {
            appendLine("# detekt profile").appendLine()
            summary.forEach { appendLine("- $it") }
            appendLine()
            table(
                "Stages",
                listOf("Stage", "Wall s", "CPU s", "Compiling bytecode s", "GC s", "Allocated MB"),
                stageRows(),
            )
            table("Memory held, by part", listOf("Part", "MB", "Required MB", "Share", "Largest classes"), heldRows())
            table(
                "Memory held, by class with its strings, arrays and collections",
                listOf("Class", "MB", "Required MB", "Objects", "Most often held by"),
                held.take(CLASS_ROWS).map {
                    val size = listOf(it.label, megabytes(it.bytes), megabytes(it.requiredBytes))
                    size + listOf(it.objects.toString(), it.heldBy)
                },
            )
            table("Memory allocated, by part", listOf("Part", "MB", "Share", "Largest classes"), allocatedRows())
            table("CPU, by part", listOf("Part", "Share", "Hottest functions"), cpuRows())
            table(
                "Waiting, summed over all threads",
                listOf("For", "s", "Longest"),
                ranked(work.waits) { name, nanos, _ -> "$name ${seconds(nanos)}" }
                    .map { (reason, nanos, details) -> listOf(reason, seconds(nanos), details) },
            )
            table(
                "Slowest rules, summed over all threads",
                listOf("Rule", "s"),
                rules.entries.sortedByDescending { it.value }.take(RULE_ROWS).map { listOf(it.key, seconds(it.value)) },
            )
        }

    private fun stageRows(): List<List<String>> =
        stages.map { stage ->
            listOf(
                stage.name,
                seconds(stage.wallNanos),
                seconds(stage.cpuNanos),
                seconds(work.bytecodeNanosByStage[stage.name] ?: 0L),
                seconds(stage.gcMillis * NANOS_PER_MILLI),
                megabytes(work.allocatedByStage[stage.name] ?: 0L),
            )
        }

    private fun heldSummary(): String =
        if (held.isEmpty()) {
            "run with -D$HEAP_PROPERTY=true to see what holds it"
        } else {
            "${megabytes(heldBytes)} MB held at the end of the analysis, " +
                "${megabytes(held.sumOf { it.requiredBytes })} MB of it required, " +
                "the rest only cached until the JVM needs it"
        }

    private fun heldRows(): List<List<String>> =
        held.groupBy { if (it.className.isEmpty()) UNOWNED else partOf(it.className) }
            .map { (part, classes) -> part to classes }
            .sortedByDescending { (_, classes) -> classes.sumOf { it.bytes } }
            .map { (part, classes) ->
                val bytes = classes.sumOf { it.bytes }
                val largest = classes.take(DETAILS).joinToString { "${it.label} ${megabytes(it.bytes)}" }
                val required = megabytes(classes.sumOf { it.requiredBytes })
                listOf(part, megabytes(bytes), required, percent(bytes, heldBytes), largest)
            }

    private fun allocatedRows(): List<List<String>> =
        ranked(work.allocated) { name, bytes, _ -> "${name.substringAfterLast('.')} ${megabytes(bytes)}" }
            .map { (part, bytes, details) ->
                listOf(part, megabytes(bytes), percent(bytes, work.allocated.total()), details)
            }

    private fun cpuRows(): List<List<String>> =
        ranked(work.samples) { name, samples, total -> "$name ${percent(samples, total)}" }
            .map { (part, samples, details) -> listOf(part, percent(samples, work.samples.total()), details) }

    private fun ranked(tally: Tally, detail: (String, Long, Long) -> String): List<Triple<String, Long, String>> {
        val total = tally.total()
        return tally.map { (part, counts) ->
            val details = counts.entries.sortedByDescending { it.value }.take(DETAILS)
                .joinToString { detail(it.key, it.value, total) }
            Triple(part, counts.values.sum(), details)
        }.sortedByDescending { it.second }
    }

    private fun Tally.total(): Long = values.sumOf { it.values.sum() }

    private fun StringBuilder.table(title: String, headers: List<String>, rows: List<List<String>>) {
        if (rows.isEmpty()) return
        appendLine("## $title").appendLine()
        (listOf(headers, headers.map { "---" }) + rows).forEach { appendLine(it.joinToString(" | ", "| ", " |")) }
        appendLine()
    }

    private companion object {
        const val DETAILS = 3
        const val CLASS_ROWS = 25
        const val RULE_ROWS = 10
        const val NANOS_PER_MILLI = 1_000_000L
        const val NANOS_PER_SECOND = 1e9
        const val BYTES_PER_MEGABYTE = 1024.0 * 1024.0
        const val PERCENT = 100.0

        fun seconds(nanos: Long): String = "%.1f".format(Locale.ROOT, nanos / NANOS_PER_SECOND)

        fun megabytes(bytes: Long): String = "%.0f".format(Locale.ROOT, bytes / BYTES_PER_MEGABYTE)

        fun percent(part: Long, whole: Long): String =
            if (whole > 0) "%.1f%%".format(Locale.ROOT, part * PERCENT / whole) else ""
    }
}
