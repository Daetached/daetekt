package dev.detekt.core.util

import kotlin.time.Duration
import kotlin.time.measureTimedValue

class PerformanceMonitor internal constructor(
    internal val profiler: Profiler,
    internal val progress: ProgressFile = ProgressFile.disabled,
) {

    private val finished: MutableList<Entry> = mutableListOf()

    constructor() : this(Profiler.disabled)

    enum class Phase {
        LoadConfig,
        CreateSettings,
        ValidateConfig,
        Parsing,
        LoadingExtensions,
        Analyzer,
        Reporting,
    }

    data class Entry(val phase: Phase, val duration: Duration)

    fun allFinished(): List<Entry> = finished

    fun <R> measure(phase: Phase, block: () -> R): R {
        progress.phase(phase.name)
        val timedBlockExecution = profiler.stage(phase.name) { measureTimedValue { block() } }
        finished.add(Entry(phase, timedBlockExecution.duration))
        return timedBlockExecution.value
    }
}
