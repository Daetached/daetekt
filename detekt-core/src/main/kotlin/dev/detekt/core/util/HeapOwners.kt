package dev.detekt.core.util

import java.io.File
import java.nio.ByteBuffer

internal class HeldMemory(
    val className: String,
    val objects: Long,
    val bytes: Long,
    val requiredBytes: Long,
    val heldBy: String,
)

/** Credits strings, arrays and collections in a heap dump to the class of the nearest object that holds them. */
internal class HeapOwners(private val dump: File, compressedReferences: Boolean = true) {
    private val types = HeapTypes(if (compressedReferences) Int.SIZE_BYTES else Long.SIZE_BYTES)

    fun held(): List<HeldMemory> {
        val index = objectIndex()
        val (owners, holders) = ownersAndHolders(index)
        val sizes = Sizes(index, types, owners, holders)
        read(sizes)
        val largest = sizes.owners().sortedByDescending { sizes.bytes[it] }
        val chains = HolderChains(types, owners, holders).commonest(largest.take(EXPLAINED_CLASSES))
        return largest.map {
            HeldMemory(types.nameOf(it), sizes.objects[it], sizes.bytes[it], sizes.required[it], chains[it].orEmpty())
        }
    }

    private fun objectIndex(): ObjectIndex {
        val catalog = Catalog(types)
        read(catalog)
        types.complete()
        return ObjectIndex(catalog.objects)
    }

    private fun ownersAndHolders(index: ObjectIndex): Pair<IntArray, IntArray> {
        val graph = HeapGraph(index, types)
        read(graph)
        return graph.owners() to graph.holders()
    }

    private fun read(visitor: HeapDumpVisitor) {
        HeapDumpReader(dump).use { it.read(visitor) }
    }

    private companion object {
        const val EXPLAINED_CLASSES = 25
    }
}

private class Catalog(private val types: HeapTypes) : HeapDumpVisitor() {
    val objects = LongList()
    private val texts = HashMap<Long, String>()

    override fun text(id: Long, value: String) {
        texts[id] = value
        if (value == "referent") types.referentNames += id
    }

    override fun loadedClass(id: Long, nameId: Long) {
        types.names[id] = texts[nameId].orEmpty().replace('/', '.')
    }

    override fun classLayout(layout: ClassLayout) = types.add(layout)

    override fun instance(id: Long, classId: Long, body: ByteBuffer, start: Int) = objects.add(id)

    override fun objectArray(id: Long, length: Int) = objects.add(id)

    override fun primitiveArray(id: Long, bytes: Long) = objects.add(id)
}

private class Sizes(
    private val index: ObjectIndex,
    private val types: HeapTypes,
    private val owners: IntArray,
    private val holders: IntArray,
) : HeapDumpVisitor() {
    val objects = LongArray(types.count + 1)
    val bytes = LongArray(types.count + 1)
    val required = LongArray(types.count + 1)

    fun owners(): List<Int> = bytes.indices.filter { bytes[it] > 0 }

    override fun instance(id: Long, classId: Long, body: ByteBuffer, start: Int) {
        val type = types.of(classId)
        val position = index.of(id)
        if (!type.isShared) objects[owners[position]]++
        add(position, type.bytes)
    }

    override fun objectArray(id: Long, length: Int) =
        add(index.of(id), types.arrayBytes(length.toLong() * types.referenceBytes))

    override fun primitiveArray(id: Long, bytes: Long) = add(index.of(id), types.arrayBytes(bytes))

    private fun add(position: Int, size: Long) {
        val owner = owners[position]
        bytes[owner] += size
        if (holders[position] != 0) required[owner] += size
    }
}

private class HolderChains(private val types: HeapTypes, private val owners: IntArray, private val holders: IntArray) {
    fun commonest(numbers: List<Int>): Map<Int, String> {
        val tallies = numbers.associateWith { HashMap<String, Int>() }
        val step = (owners.size / SAMPLES).coerceAtLeast(1)
        for (position in owners.indices step step) {
            val tally = tallies[owners[position]]
            if (tally != null && holders[position] != 0) tally.merge(chainOf(position), 1, Int::plus)
        }
        return tallies.mapValues { (_, tally) ->
            val (chain, count) = tally.maxByOrNull { it.value } ?: return@mapValues ""
            "$chain (${count * PERCENT / tally.values.sum()}%)"
        }
    }

    private fun chainOf(start: Int): String {
        val chain = ArrayList<String>()
        var last = owners[start]
        var holder = holders[start]
        var steps = 0
        while (holder > 0 && chain.size < CHAIN_LENGTH && steps++ < MAX_STEPS) {
            val owner = owners[holder - 1]
            if (owner != 0 && owner != last) {
                chain += types.nameOf(owner).substringAfterLast('.')
                last = owner
            }
            holder = holders[holder - 1]
        }
        if (holder == GC_ROOT) chain += "JVM root"
        if (holder < GC_ROOT) chain += "static in ${types.nameOf(GC_ROOT - holder).substringAfterLast('.')}"
        return chain.joinToString(" < ")
    }

    private companion object {
        const val SAMPLES = 1_000_000
        const val CHAIN_LENGTH = 5
        const val MAX_STEPS = 500
        const val PERCENT = 100
    }
}
