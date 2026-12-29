package dev.detekt.core.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class HeapOwnersSpec {

    @Test
    fun `says what is required and what holds it`(@TempDir dir: File) {
        val dump = dir.resolve("heap.hprof")
        dump.writeBytes(
            dumpOf {
                layout(HOLDER, REFERENCE_TYPE)
                layout(NODE, REFERENCE_TYPE)
                layout(LIST, REFERENCE_TYPE, INT_TYPE)
                layout(REFERENCE, REFERENCE_TYPE)
                layout(CACHED)
                root(objectAt(0))
                root(objectAt(5))
                instance(objectAt(0), HOLDER) { writeLong(objectAt(1)) }
                instance(objectAt(1), NODE) { writeLong(objectAt(2)) }
                instance(objectAt(2), LIST) {
                    writeLong(objectAt(3))
                    writeInt(1)
                }
                objectArray(objectAt(3), objectAt(4))
                byteArray(objectAt(4))
                instance(objectAt(5), REFERENCE) { writeLong(objectAt(6)) }
                instance(objectAt(6), CACHED) { }
            }
        )

        val held = HeapOwners(dump).held().associateBy { it.className }

        assertThat(held.keys).containsExactlyInAnyOrder("sample.Holder", "sample.Node", "sample.Cached", "")
        val node = held.getValue("sample.Node")
        assertThat(node.objects).isEqualTo(1)
        assertThat(node.bytes).isEqualTo(16L + 24L + 24L + BYTE_ARRAY_SIZE)
        assertThat(node.requiredBytes).isEqualTo(node.bytes)
        assertThat(node.heldBy).isEqualTo("Holder < JVM root (100%)")
        assertThat(held.getValue("sample.Cached").requiredBytes).isZero()
    }

    private fun objectAt(position: Int): Long = FIRST_OBJECT + position * OBJECT_DISTANCE

    private fun dumpOf(heap: DataOutputStream.() -> Unit): ByteArray {
        val names = mapOf(
            HOLDER to "sample/Holder",
            NODE to "sample/Node",
            LIST to "java/util/ArrayList",
            REFERENCE to "java/lang/ref/Reference",
            CACHED to "sample/Cached",
        )
        return bytesOf {
            write("JAVA PROFILE 1.0.2".toByteArray())
            writeByte(0)
            writeInt(Long.SIZE_BYTES)
            writeLong(0)
            text(REFERENT_NAME, "referent")
            names.forEach { (id, name) ->
                text(id + NAME_OFFSET, name)
                record(0x02) {
                    writeInt(1)
                    writeLong(id)
                    writeInt(0)
                    writeLong(id + NAME_OFFSET)
                }
            }
            record(0x1c, heap)
            record(0x2c) { }
        }
    }

    private fun DataOutputStream.text(id: Long, value: String) {
        record(0x01) {
            writeLong(id)
            write(value.toByteArray())
        }
    }

    private fun DataOutputStream.record(tag: Int, body: DataOutputStream.() -> Unit) {
        val bytes = bytesOf(body)
        writeByte(tag)
        writeInt(0)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.root(id: Long) {
        writeByte(0xff)
        writeLong(id)
    }

    private fun DataOutputStream.layout(id: Long, vararg fields: Int) {
        writeByte(0x20)
        writeLong(id)
        writeInt(0)
        repeat(6) { writeLong(0) }
        writeInt(0)
        writeShort(0)
        writeShort(0)
        writeShort(fields.size)
        fields.forEach {
            writeLong(REFERENT_NAME)
            writeByte(it)
        }
    }

    private fun DataOutputStream.instance(id: Long, classId: Long, fields: DataOutputStream.() -> Unit) {
        val bytes = bytesOf(fields)
        writeByte(0x21)
        writeLong(id)
        writeInt(0)
        writeLong(classId)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.objectArray(id: Long, element: Long) {
        writeByte(0x22)
        writeLong(id)
        writeInt(0)
        writeInt(1)
        writeLong(0)
        writeLong(element)
    }

    private fun DataOutputStream.byteArray(id: Long) {
        writeByte(0x23)
        writeLong(id)
        writeInt(0)
        writeInt(BYTE_ARRAY_LENGTH)
        writeByte(BYTE_TYPE)
        write(ByteArray(BYTE_ARRAY_LENGTH))
    }

    private fun bytesOf(write: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

    private companion object {
        const val HOLDER = 0x100L
        const val NODE = 0x200L
        const val LIST = 0x300L
        const val REFERENCE = 0x400L
        const val CACHED = 0x500L
        const val NAME_OFFSET = 0x1000L
        const val REFERENT_NAME = 0x9000L
        const val FIRST_OBJECT = 0x10000L
        const val OBJECT_DISTANCE = 0x400L
        const val BYTE_TYPE = 8
        const val INT_TYPE = 10
        const val BYTE_ARRAY_LENGTH = 1000
        const val BYTE_ARRAY_SIZE = 1016L
    }
}
