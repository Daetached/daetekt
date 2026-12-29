package dev.detekt.core.util

internal class HeapType(val number: Int, val layout: ClassLayout) {
    var name = ""
    var isShared = false
    var references = IntArray(0)
    var weakReference = -1
    var bytes = 0L
}

internal class HeapTypes(val referenceBytes: Int) {
    val names = HashMap<Long, String>()
    val referentNames = HashSet<Long>()
    private val types = ArrayList<HeapType>()
    private val byId = HashMap<Long, HeapType>()
    private var slots = arrayOfNulls<HeapType>(1)

    val count: Int
        get() = types.size

    fun add(layout: ClassLayout) {
        val type = HeapType(types.size + 1, layout)
        types += type
        byId[layout.id] = type
    }

    fun complete() {
        slots = arrayOfNulls(Integer.highestOneBit(types.size.coerceAtLeast(1)) * TABLE_SPARSENESS)
        types.forEach { type ->
            describe(type)
            var slot = slotOf(type.layout.id)
            while (slots[slot] != null) slot = next(slot)
            slots[slot] = type
        }
    }

    fun of(id: Long): HeapType {
        var slot = slotOf(id)
        while (true) {
            val type = checkNotNull(slots[slot]) { "The heap dump has no class for id $id." }
            if (type.layout.id == id) return type
            slot = next(slot)
        }
    }

    fun nameOf(number: Int): String = if (number == 0) "" else types[number - 1].name

    fun arrayBytes(content: Long): Long = aligned(ARRAY_HEADER + content)

    private fun describe(type: HeapType) {
        val references = ArrayList<Int>()
        var offset = 0
        var bytes = OBJECT_HEADER
        generateSequence(type) { byId[it.layout.superId] }.forEach { declaring ->
            val isReference = names[declaring.layout.id] == "java.lang.ref.Reference"
            declaring.layout.fields.forEachIndexed { position, field ->
                if (field == REFERENCE_TYPE) {
                    references += offset
                    val name = declaring.layout.fieldNames[position]
                    if (isReference && name in referentNames) type.weakReference = offset
                }
                offset += dumpedSizeOf(field)
                bytes += if (field == REFERENCE_TYPE) referenceBytes else dumpedSizeOf(field)
            }
        }
        type.name = names[type.layout.id].orEmpty()
        type.isShared = type.name.isEmpty() || isShared(type.name)
        type.references = references.toIntArray()
        type.bytes = aligned(bytes)
    }

    private fun slotOf(id: Long): Int = next((id shr OBJECT_ALIGNMENT_SHIFT).hashCode())

    private fun next(slot: Int): Int = (slot + 1) and (slots.size - 1)

    private fun aligned(bytes: Long): Long = (bytes + ALIGNMENT_MASK) and ALIGNMENT_MASK.inv()

    private companion object {
        const val TABLE_SPARSENESS = 4
        const val OBJECT_HEADER = 12L
        const val ARRAY_HEADER = 16L
        const val ALIGNMENT_MASK = 7L
    }
}
