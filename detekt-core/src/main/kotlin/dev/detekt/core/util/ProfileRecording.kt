package dev.detekt.core.util

import jdk.jfr.Recording
import jdk.jfr.consumer.RecordedEvent
import jdk.jfr.consumer.RecordedFrame
import jdk.jfr.consumer.RecordedThread
import jdk.jfr.consumer.RecordingFile
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

private const val CPU_EVENT = "jdk.ExecutionSample"
private const val ALLOCATION_EVENT = "jdk.ObjectAllocationSample"
private const val BYTECODE_EVENT = "jdk.Compilation"

private val waitEvents = mapOf(
    "jdk.JavaMonitorEnter" to "a lock",
    "jdk.ThreadPark" to "another thread",
    "jdk.FileRead" to "a file",
)

internal typealias Tally = HashMap<String, HashMap<String, Long>>

internal class RecordedWork {
    val samples: Tally = Tally()
    val allocated: Tally = Tally()
    val allocatedByStage = HashMap<String, Long>()
    val bytecodeNanosByStage = HashMap<String, Long>()
    val waits: Tally = Tally()
}

internal class ProfileRecording private constructor(private val recording: Recording, private val owner: String) {

    fun finish(file: Path, stages: List<Stage>): RecordedWork {
        recording.use {
            it.stop()
            it.dump(file)
        }
        val work = RecordedWork()
        RecordingFile(file).use { events ->
            while (events.hasMoreEvents()) work.accept(events.readEvent(), stages)
        }
        return work
    }

    private fun RecordedWork.accept(event: RecordedEvent, stages: List<Stage>) {
        val frame = event.stackTrace?.frames.orEmpty().firstOrNull { !isShared(it.className) }
        val part = frame?.let { partOf(it.className) } ?: "other code"
        when (event.eventType.name) {
            BYTECODE_EVENT ->
                bytecodeNanosByStage.merge(stages.at(event.startTime), event.duration.toNanos(), Long::plus)

            CPU_EVENT -> if (isOwn(event.getThread("sampledThread"))) {
                samples.getOrPut(part, ::HashMap).merge(frame?.shortName.orEmpty(), 1L, Long::plus)
            }

            ALLOCATION_EVENT -> if (isOwn(event.thread)) {
                val bytes = event.getLong("weight")
                allocated.getOrPut(part, ::HashMap).merge(event.getClass("objectClass").name, bytes, Long::plus)
                allocatedByStage.merge(stages.at(event.startTime), bytes, Long::plus)
            }

            in waitEvents -> if (event.thread?.javaName.orEmpty().startsWith(THREAD_PREFIX)) {
                waits.getOrPut(waitEvents.getValue(event.eventType.name), ::HashMap)
                    .merge(frame?.shortName.orEmpty(), event.duration.toNanos(), Long::plus)
            }
        }
    }

    private fun isOwn(thread: RecordedThread?): Boolean {
        val name = thread?.javaName.orEmpty()
        return name == owner || name.startsWith(THREAD_PREFIX) || name.startsWith("ForkJoinPool.commonPool")
    }

    private fun List<Stage>.at(time: Instant): String =
        firstOrNull { !time.isBefore(it.from) && !time.isAfter(it.to) }?.name.orEmpty()

    companion object {
        private const val SAMPLE_MILLIS = 20L
        private const val THREAD_PREFIX = "detekt-"

        fun start(): ProfileRecording {
            val recording = Recording()
            recording.enable(CPU_EVENT).withPeriod(Duration.ofMillis(SAMPLE_MILLIS))
            recording.enable(ALLOCATION_EVENT).with("throttle", "500/s")
            recording.enable(BYTECODE_EVENT).withThreshold(Duration.ZERO).withoutStackTrace()
            waitEvents.keys.forEach { recording.enable(it).withThreshold(Duration.ofMillis(1)) }
            recording.enable("jdk.Deoptimization").withoutStackTrace()
            recording.enable("jdk.ClassLoad").withThreshold(Duration.ZERO).withoutStackTrace()
            recording.disable("org.jetbrains.kotlin.LLPhase")
            recording.start()
            return ProfileRecording(recording, Thread.currentThread().name)
        }
    }
}

private val RecordedFrame.className: String
    get() = method.type.name

private val RecordedFrame.shortName: String
    get() = "${className.substringAfterLast('.')}.${method.name}"
