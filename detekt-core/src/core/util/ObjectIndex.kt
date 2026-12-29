package dev.detekt.core.util

internal const val OBJECT_ALIGNMENT_SHIFT = 3

private const val CHUNK_SHIFT = 20
private const val CHUNK_MASK = (1 shl CHUNK_SHIFT) - 1

internal class LongList {
    private val chunks = ArrayList<LongArray>()
    var size = 0
        private set

    fun add(value: Long) {
        if (size == chunks.size shl CHUNK_SHIFT) chunks += LongArray(1 shl CHUNK_SHIFT)
        chunks[size shr CHUNK_SHIFT][size and CHUNK_MASK] = value
        size++
    }

    operator fun get(position: Int): Long = chunks[position shr CHUNK_SHIFT][position and CHUNK_MASK]

    fun range(): LongRange {
        var lowest = Long.MAX_VALUE
        var highest = 0L
        for (position in 0 until size) {
            lowest = minOf(lowest, this[position])
            highest = maxOf(highest, this[position])
        }
        return lowest..highest
    }
}

internal class IntList {
    private val chunks = ArrayList<IntArray>()
    var size = 0
        private set

    fun add(value: Int) {
        if (size == chunks.size shl CHUNK_SHIFT) chunks += IntArray(1 shl CHUNK_SHIFT)
        chunks[size shr CHUNK_SHIFT][size and CHUNK_MASK] = value
        size++
    }

    operator fun get(position: Int): Int = chunks[position shr CHUNK_SHIFT][position and CHUNK_MASK]
}

internal class ObjectIndex(addresses: LongList) {
    val size: Int = addresses.size
    private val range: LongRange = addresses.range()
    private val first: Long = range.first
    private val present = LongArray(if (range.isEmpty()) 0 else (wordOf(range.last) + 1).toInt())
    private val before = IntArray(present.size)

    init {
        for (position in 0 until size) {
            val address = addresses[position]
            val word = wordOf(address).toInt()
            present[word] = present[word] or bitOf(address)
        }
        for (word in 1 until present.size) before[word] = before[word - 1] + present[word - 1].countOneBits()
    }

    fun of(address: Long): Int {
        val word = wordOf(address)
        if (address < first || word >= present.size) return -1
        val bits = present[word.toInt()]
        val bit = bitOf(address)
        return if (bits and bit == 0L) -1 else before[word.toInt()] + (bits and (bit - 1)).countOneBits()
    }

    private fun wordOf(address: Long): Long = (address - first shr OBJECT_ALIGNMENT_SHIFT) / Long.SIZE_BITS

    private fun bitOf(address: Long): Long = 1L shl (address - first shr OBJECT_ALIGNMENT_SHIFT).toInt()
}
