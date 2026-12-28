package dev.detekt.core.util

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

internal const val REFERENCE_TYPE = 2

private const val BOOLEAN_TYPE = 4
private const val CHAR_TYPE = 5
private const val FLOAT_TYPE = 6
private const val DOUBLE_TYPE = 7
private const val BYTE_TYPE = 8
private const val SHORT_TYPE = 9
private const val INT_TYPE = 10
private const val LONG_TYPE = 11

internal fun dumpedSizeOf(type: Int): Int =
    when (type) {
        BOOLEAN_TYPE, BYTE_TYPE -> Byte.SIZE_BYTES
        CHAR_TYPE, SHORT_TYPE -> Short.SIZE_BYTES
        FLOAT_TYPE, INT_TYPE -> Int.SIZE_BYTES
        REFERENCE_TYPE, DOUBLE_TYPE, LONG_TYPE -> Long.SIZE_BYTES
        else -> throw IOException("Unknown field type $type in the heap dump.")
    }

internal class ClassLayout(
    val id: Long,
    val superId: Long,
    val fields: IntArray,
    val fieldNames: LongArray,
    val statics: LongArray,
)

internal abstract class HeapDumpVisitor {
    open fun text(id: Long, value: String) = Unit
    open fun loadedClass(id: Long, nameId: Long) = Unit
    open fun root(id: Long) = Unit
    open fun classLayout(layout: ClassLayout) = Unit
    open fun instance(id: Long, classId: Long, body: ByteBuffer, start: Int) = Unit
    open fun objectArray(id: Long, length: Int) = Unit
    open fun arrayElement(id: Long) = Unit
    open fun primitiveArray(id: Long, bytes: Long) = Unit
}

internal class HeapDumpReader(file: File) : Closeable {
    private val input = HeapDumpInput(file)

    fun read(visitor: HeapDumpVisitor) {
        skipFormatName()
        val idBytes = input.int()
        if (idBytes != Long.SIZE_BYTES) throw IOException("Heap dumps with $idBytes byte ids are not supported.")
        input.skip(TIMESTAMP_BYTES)
        while (input.hasMore()) record(visitor)
    }

    override fun close() {
        input.close()
    }

    private fun skipFormatName() {
        var character = input.unsignedByte()
        while (character != 0) character = input.unsignedByte()
    }

    private fun record(visitor: HeapDumpVisitor) {
        val tag = input.unsignedByte()
        input.skip(NUMBER_BYTES)
        val length = input.int().toLong() and UNSIGNED_INT
        when (tag) {
            TEXT -> visitor.text(input.long(), input.text((length - Long.SIZE_BYTES).toInt()))

            LOADED_CLASS -> {
                input.skip(NUMBER_BYTES)
                val id = input.long()
                input.skip(NUMBER_BYTES)
                visitor.loadedClass(id, input.long())
            }

            HEAP, HEAP_SEGMENT -> {
                val end = input.consumed + length
                while (input.consumed < end) heapRecord(visitor)
            }

            else -> input.skip(length)
        }
    }

    private fun heapRecord(visitor: HeapDumpVisitor) {
        when (val tag = input.unsignedByte()) {
            CLASS_LAYOUT -> classLayout(visitor)
            INSTANCE -> instance(visitor)
            OBJECT_ARRAY -> objectArray(visitor)
            PRIMITIVE_ARRAY -> primitiveArray(visitor)
            else -> root(visitor, rootSizes[tag] ?: throw IOException("Unknown record $tag in the heap dump."))
        }
    }

    private fun root(visitor: HeapDumpVisitor, bytes: Long) {
        visitor.root(input.long())
        input.skip(bytes - ID_BYTES)
    }

    private fun classLayout(visitor: HeapDumpVisitor) {
        val id = input.long()
        input.skip(NUMBER_BYTES)
        val superId = input.long()
        input.skip(CLASS_HEADER_REST)
        repeat(input.unsignedShort()) {
            input.skip(Short.SIZE_BYTES.toLong())
            input.skip(dumpedSizeOf(input.unsignedByte()).toLong())
        }
        val statics = LongArray(input.unsignedShort()) { staticReference() }
        val fieldNames = LongArray(input.unsignedShort())
        val fields = IntArray(fieldNames.size) {
            fieldNames[it] = input.long()
            input.unsignedByte()
        }
        visitor.classLayout(ClassLayout(id, superId, fields, fieldNames, statics))
    }

    private fun staticReference(): Long {
        input.skip(ID_BYTES)
        val type = input.unsignedByte()
        if (type == REFERENCE_TYPE) return input.long()
        input.skip(dumpedSizeOf(type).toLong())
        return 0L
    }

    private fun instance(visitor: HeapDumpVisitor) {
        val id = input.long()
        input.skip(NUMBER_BYTES)
        val classId = input.long()
        val bytes = input.int()
        input.await(bytes)
        visitor.instance(id, classId, input.buffer, input.buffer.position())
        input.skip(bytes.toLong())
    }

    private fun objectArray(visitor: HeapDumpVisitor) {
        val id = input.long()
        input.skip(NUMBER_BYTES)
        val length = input.int()
        input.skip(ID_BYTES)
        visitor.objectArray(id, length)
        repeat(length) { visitor.arrayElement(input.long()) }
    }

    private fun primitiveArray(visitor: HeapDumpVisitor) {
        val id = input.long()
        input.skip(NUMBER_BYTES)
        val length = input.int()
        val bytes = length.toLong() * dumpedSizeOf(input.unsignedByte())
        visitor.primitiveArray(id, bytes)
        input.skip(bytes)
    }

    private companion object {
        const val UNSIGNED_INT = 0xffffffffL
        const val TIMESTAMP_BYTES = 8L
        const val NUMBER_BYTES = 4L
        const val ID_BYTES = 8L
        const val CLASS_HEADER_REST = 5 * ID_BYTES + NUMBER_BYTES
        const val TEXT = 0x01
        const val LOADED_CLASS = 0x02
        const val HEAP = 0x0c
        const val HEAP_SEGMENT = 0x1c
        const val CLASS_LAYOUT = 0x20
        const val INSTANCE = 0x21
        const val OBJECT_ARRAY = 0x22
        const val PRIMITIVE_ARRAY = 0x23
        val rootSizes: Map<Int, Long> = mapOf(
            0xff to 8L,
            0x01 to 16L,
            0x02 to 16L,
            0x03 to 16L,
            0x04 to 12L,
            0x05 to 8L,
            0x06 to 12L,
            0x07 to 8L,
            0x08 to 16L,
        )
    }
}
