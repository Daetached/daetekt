package dev.detekt.core.util

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE

internal class ProgressFile(private val file: File?) {
    private var phase = ""
    private var total = 0
    private var done = 0
    private var writtenAt = 0L

    @Synchronized
    fun phase(name: String) {
        if (file == null) return
        phase = name
        total = 0
        done = 0
        write(name)
    }

    @Synchronized
    fun files(count: Int) {
        total = count
        done = 0
    }

    @Synchronized
    fun fileDone(name: String) {
        if (file == null) return
        done++
        if (done == total || System.nanoTime() - writtenAt >= INTERVAL_NANOS) write("$phase $done/$total $name")
    }

    private fun write(state: String) {
        val bytes = state.toByteArray()
        try {
            FileChannel.open(checkNotNull(file).toPath(), CREATE, WRITE).use { channel ->
                channel.write(ByteBuffer.wrap(bytes), 0L)
                channel.truncate(bytes.size.toLong())
            }
        } catch (_: IOException) {
            return
        } finally {
            writtenAt = System.nanoTime()
        }
    }

    companion object {
        const val FILE_PROPERTY = "detekt.progressFile"
        private const val INTERVAL_NANOS = 100_000_000L

        val disabled = ProgressFile(null)

        fun fromSystemProperties(): ProgressFile {
            val path = System.getProperty(FILE_PROPERTY)
            return if (path.isNullOrBlank()) disabled else ProgressFile(File(path))
        }
    }
}
