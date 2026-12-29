package dev.detekt.core.util

import com.sun.management.HotSpotDiagnosticMXBean
import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.LongAdder
import kotlin.io.path.deleteIfExists

internal class Stage(
    val name: String,
    val from: Instant,
    val to: Instant,
    val wallNanos: Long,
    val cpuNanos: Long,
    val gcMillis: Long,
)

internal class Profiler(private val output: Path?) {
    val enabled: Boolean = output != null
    private val started = System.nanoTime()
    private val excludedNanos = LongAdder()
    private val workerNanos = LongAdder()
    private val workerWallNanos = LongAdder()
    private val rules = ConcurrentHashMap<String, LongAdder>()
    private val headlines = ConcurrentLinkedQueue<String>()
    private val stages = ConcurrentLinkedQueue<Stage>()
    private val recording = if (enabled) ProfileRecording.start() else null
    private val heapPools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
    private var peakBytes = 0L

    init {
        if (enabled) heapPools.forEach { it.resetPeakUsage() }
    }

    fun headline(text: String) {
        if (enabled) headlines += text
    }

    fun <R> stage(name: String, block: () -> R): R {
        if (!enabled) return block()
        val from = Instant.now()
        val start = System.nanoTime()
        val cpu = processNanos()
        val gc = gcMillis()
        try {
            return block()
        } finally {
            val wall = System.nanoTime() - start
            stages += Stage(name, from, Instant.now(), wall, processNanos() - cpu, gcMillis() - gc)
        }
    }

    inline fun <R> rule(name: String, block: () -> R): R {
        if (!enabled) return block()
        val start = System.nanoTime()
        try {
            return block()
        } finally {
            addRuleTime(name, System.nanoTime() - start)
        }
    }

    fun addRuleTime(name: String, nanos: Long) {
        rules.computeIfAbsent(name) { LongAdder() }.add(nanos)
    }

    fun <R> worker(block: () -> R): R {
        if (!enabled) return block()
        val threads = ManagementFactory.getThreadMXBean()
        val wallStart = System.nanoTime()
        val start = threads.currentThreadCpuTime
        try {
            return block()
        } finally {
            workerNanos.add(threads.currentThreadCpuTime - start)
            workerWallNanos.add(System.nanoTime() - wallStart)
        }
    }

    fun dumpHeap() {
        val target = output ?: return
        peakBytes = heapPools.sumOf { it.peakUsage?.used ?: 0L }
        if (System.getProperty(HEAP_PROPERTY) != "true") return
        val start = System.nanoTime()
        val dump = heapDumpOf(target)
        dump.deleteIfExists()
        ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean::class.java).dumpHeap(dump.toString(), true)
        excludedNanos.add(System.nanoTime() - start)
    }

    fun report(): ProfileReport? {
        val target = output ?: return null
        val wall = System.nanoTime() - started - excludedNanos.sum()
        val finished = stages.sortedBy { it.from }
        val dump = heapDumpOf(target)
        try {
            val file = dump.toFile()
            return ProfileReport(
                wallNanos = wall,
                workerNanos = workerNanos.sum(),
                workerWallNanos = workerWallNanos.sum(),
                peakBytes = peakBytes,
                headlines = headlines.toList(),
                stages = finished,
                work = checkNotNull(recording).finish(target.sibling(".jfr"), finished),
                held = if (file.exists()) HeapOwners(file, hasCompressedReferences()).held() else emptyList(),
                rules = rules.mapValues { it.value.sum() },
            )
        } finally {
            dump.deleteIfExists()
        }
    }

    private fun processNanos(): Long =
        (ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean)?.processCpuTime ?: 0L

    private fun gcMillis(): Long =
        ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime.coerceAtLeast(0L) }

    companion object {
        val disabled = Profiler(null)
    }
}

internal const val HEAP_PROPERTY = "detekt.profile.heap"

private const val COMPRESSED_REFERENCES_LIMIT = 32L * 1024 * 1024 * 1024

private fun heapDumpOf(report: Path): Path = report.toAbsolutePath().sibling(".hprof")

private fun Path.sibling(extension: String): Path = resolveSibling(fileName.toString().removeSuffix(".md") + extension)

private fun hasCompressedReferences(): Boolean = Runtime.getRuntime().maxMemory() < COMPRESSED_REFERENCES_LIMIT
