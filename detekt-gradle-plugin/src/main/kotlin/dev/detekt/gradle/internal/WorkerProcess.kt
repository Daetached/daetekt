package dev.detekt.gradle.internal

import org.gradle.api.JavaVersion
import org.gradle.workers.WorkQueue
import org.gradle.workers.WorkerExecutor

private const val UNSAFE_MEMORY_FLAG_SINCE = 23

internal fun WorkerExecutor.detektProcess(): WorkQueue =
    processIsolation { spec ->
        if (JavaVersion.current().majorVersion.toInt() >= UNSAFE_MEMORY_FLAG_SINCE) {
            spec.forkOptions.jvmArgs("--sun-misc-unsafe-memory-access=allow")
        }
    }
