package dev.detekt.core.util

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

internal class HeapDumpInput(file: File) : Closeable {
    val buffer: ByteBuffer = ByteBuffer.allocate(BUFFER_BYTES).limit(0)
    var consumed = 0L
        private set
    private val channel = FileInputStream(file).channel

    fun text(length: Int): String {
        val bytes = ByteArray(length)
        var filled = 0
        while (filled < length) {
            await(1)
            val count = minOf(buffer.remaining(), length - filled)
            buffer.get(bytes, filled, count)
            filled += count
        }
        consumed += length
        return bytes.decodeToString()
    }

    fun unsignedByte(): Int = take(Byte.SIZE_BYTES).get().toInt() and UNSIGNED_BYTE

    fun unsignedShort(): Int = take(Short.SIZE_BYTES).getShort().toInt() and UNSIGNED_SHORT

    fun int(): Int = take(Int.SIZE_BYTES).getInt()

    fun long(): Long = take(Long.SIZE_BYTES).getLong()

    fun skip(bytes: Long) {
        consumed += bytes
        val buffered = minOf(bytes, buffer.remaining().toLong())
        buffer.position(buffer.position() + buffered.toInt())
        if (bytes > buffered) channel.position(channel.position() + bytes - buffered)
    }

    fun hasMore(): Boolean = buffer.hasRemaining() || fill()

    fun await(bytes: Int) {
        while (buffer.remaining() < bytes) {
            if (!fill()) throw EOFException("The heap dump ends early.")
        }
    }

    override fun close() {
        channel.close()
    }

    private fun take(bytes: Int): ByteBuffer {
        await(bytes)
        consumed += bytes
        return buffer
    }

    private fun fill(): Boolean {
        buffer.compact()
        val count = channel.read(buffer)
        buffer.flip()
        return count > 0
    }

    private companion object {
        const val BUFFER_BYTES = 1 shl 20
        const val UNSIGNED_BYTE = 0xff
        const val UNSIGNED_SHORT = 0xffff
    }
}
