package dev.detekt.core

import dev.detekt.core.util.Profiler
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal class SessionPlan(val sessions: List<Map<Path, KtFile>>, val slices: List<List<Path>>)

internal fun partitionFiles(files: List<Pair<Path, Int>>, count: Int): List<Set<Path>> {
    require(count >= 1) { "count must be at least 1 but was $count." }
    val sorted = files.sortedBy { it.first }
    val total = sorted.sumOf { it.second.toLong() }
    val slices = mutableListOf<Set<Path>>()
    val current = mutableSetOf<Path>()
    var consumed = 0L
    sorted.forEachIndexed { index, (path, size) ->
        current.add(path)
        consumed += size
        val remainingFiles = sorted.size - index - 1
        val remainingSlices = count - slices.size - 1
        val boundary = total * (slices.size + 1) / count
        if (remainingSlices > 0 && (consumed >= boundary || remainingFiles <= remainingSlices)) {
            slices.add(current.toSet())
            current.clear()
        }
    }
    if (current.isNotEmpty()) slices.add(current.toSet())
    return slices
}

internal fun planSessions(primaryFiles: List<KtFile>, sessionFiles: List<List<KtFile>>): SessionPlan {
    val slices = partitionFiles(primaryFiles.map { it.absolutePath() to it.textLength }, sessionFiles.size)
    return SessionPlan(
        sessions = sessionFiles.map { files -> files.associateBy { it.absolutePath() } },
        slices = List(sessionFiles.size) { index -> slices.getOrNull(index)?.toList().orEmpty() },
    )
}

internal fun <T : Any> runOnSessions(plan: SessionPlan, profiler: Profiler, work: (KtFile) -> T): Map<Path, T> {
    val threadNumber = AtomicInteger()
    val failed = AtomicBoolean(false)
    val queues = plan.slices.map(::SliceQueue)
    val results = ConcurrentHashMap<Path, T>()
    val pool = Executors.newFixedThreadPool(plan.sessions.size) { runnable ->
        Thread(runnable, "detekt-session-${threadNumber.incrementAndGet()}").apply { isDaemon = true }
    }
    try {
        val futures = plan.sessions.mapIndexed { index, files ->
            pool.submit(
                Callable {
                    profiler.worker {
                        var next = queues[index].takeFirst() ?: steal(queues)
                        while (next != null && !failed.get()) {
                            val path: Path = next
                            results[path] = runCatching { work(files.getValue(path)) }
                                .onFailure { failed.set(true) }
                                .getOrThrow()
                            next = queues[index].takeFirst() ?: steal(queues)
                        }
                    }
                }
            )
        }
        val outcomes = futures.map { future -> runCatching { future.get() } }
        outcomes.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { error ->
            throw (error as? ExecutionException)?.cause ?: error
        }
        return results
    } finally {
        pool.shutdown()
    }
}

private fun steal(queues: List<SliceQueue>): Path? {
    while (true) {
        val victim = queues.maxByOrNull { it.remaining() }?.takeIf { it.remaining() > 0 } ?: return null
        victim.takeLast()?.let { return it }
    }
}

private class SliceQueue(private val paths: List<Path>) {
    private var head = 0
    private var tail = paths.size

    @Synchronized
    fun takeFirst(): Path? = if (head < tail) paths[head++] else null

    @Synchronized
    fun takeLast(): Path? = if (head < tail) paths[--tail] else null

    @Synchronized
    fun remaining(): Int = tail - head
}
