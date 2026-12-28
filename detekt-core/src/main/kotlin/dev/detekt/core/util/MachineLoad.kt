package dev.detekt.core.util

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory

internal class MachineLoad {

    private val system: OperatingSystemMXBean? =
        ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean

    private val processors: Int = Runtime.getRuntime().availableProcessors()

    private val stages = LinkedHashMap<String, Usage>()

    private var lastNanos: Long = 0L

    private var lastCpuNanos: Long = 0L

    fun start() {
        if (system == null) return
        system.getCpuLoad()
        lastCpuNanos = system.processCpuTime
        lastNanos = System.nanoTime()
    }

    fun sample(stage: String) {
        if (system == null) return
        val now = System.nanoTime()
        val elapsed = now - lastNanos
        if (elapsed < INTERVAL_NANOS) return
        val load = system.cpuLoad
        val cpuNanos = system.processCpuTime
        record(stage, elapsed, load, cpuNanos - lastCpuNanos, system.freeMemorySize)
        lastNanos = now
        lastCpuNanos = cpuNanos
    }

    fun record(stage: String, elapsedNanos: Long, load: Double, ownCpuNanos: Long, freeBytes: Long) {
        if (load.isNaN() || load < 0) return
        val usage = stages.getOrPut(stage) { Usage() }
        usage.elapsedNanos += elapsedNanos
        usage.otherCpuNanos += (load * processors * elapsedNanos - ownCpuNanos).coerceAtLeast(0.0)
        usage.leastFreeBytes = minOf(usage.leastFreeBytes, freeBytes)
    }

    fun usageIn(stage: String): Usage? = stages[stage]

    fun total(): Usage? =
        stages.values.takeIf { it.isNotEmpty() }?.let { all ->
            Usage().apply {
                elapsedNanos = all.sumOf { it.elapsedNanos }
                otherCpuNanos = all.sumOf { it.otherCpuNanos }
                leastFreeBytes = all.minOf { it.leastFreeBytes }
            }
        }

    class Usage {
        var elapsedNanos: Long = 0L
        var otherCpuNanos: Double = 0.0
        var leastFreeBytes: Long = Long.MAX_VALUE

        val otherCores: Double
            get() = otherCpuNanos / elapsedNanos
    }

    private companion object {
        const val INTERVAL_NANOS = 1_000_000_000L
    }
}
