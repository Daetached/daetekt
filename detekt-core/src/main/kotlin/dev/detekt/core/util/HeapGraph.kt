package dev.detekt.core.util

import java.nio.ByteBuffer
import kotlin.math.abs

internal const val GC_ROOT = -1

/** The references between all objects of a heap dump. A reference that does not keep its target alive is negative. */
internal class HeapGraph(private val index: ObjectIndex, private val types: HeapTypes) : HeapDumpVisitor() {
    private val firstReference = IntArray(index.size)
    private val references = IntList().apply { add(0) }
    private val ownTypes = IntArray(index.size)
    private val roots = LongList()
    private val layouts = ArrayList<ClassLayout>()
    private var remainingElements = 0

    override fun root(id: Long) = roots.add(id)

    override fun classLayout(layout: ClassLayout) {
        layouts += layout
    }

    override fun instance(id: Long, classId: Long, body: ByteBuffer, start: Int) {
        val type = types.of(classId)
        val position = index.of(id)
        if (!type.isShared) ownTypes[position] = type.number
        if (type.references.isEmpty()) return
        firstReference[position] = references.size
        for (offset in type.references) addReference(body.getLong(start + offset), offset != type.weakReference)
        references.add(0)
    }

    override fun objectArray(id: Long, length: Int) {
        if (length == 0) return
        firstReference[index.of(id)] = references.size
        remainingElements = length
    }

    override fun arrayElement(id: Long) {
        addReference(id, true)
        if (--remainingElements == 0) references.add(0)
    }

    private fun addReference(id: Long, isStrong: Boolean) {
        val target = index.of(id) + 1
        if (target > 0) references.add(if (isStrong) target else -target)
    }

    fun owners(): IntArray {
        val walk = Walk(ownTypes)
        walk.enqueueMarked()
        layouts.map { types.of(it.id) to it.statics }.filterNot { it.first.isShared }.forEach { (type, statics) ->
            statics.forEach { walk.mark(index.of(it), type.number) }
        }
        walk.run(followsWeak = true) { position -> ownTypes[position] }
        return ownTypes
    }

    fun holders(): IntArray {
        val holders = IntArray(index.size)
        val walk = Walk(holders)
        for (position in 0 until roots.size) walk.mark(index.of(roots[position]), GC_ROOT)
        layouts.forEach { layout ->
            layout.statics.forEach { walk.mark(index.of(it), GC_ROOT - types.of(layout.id).number) }
        }
        walk.run(followsWeak = false) { position -> position + 1 }
        return holders
    }

    private inner class Walk(private val marks: IntArray) {
        private val queue = IntArray(marks.size)
        private var queued = 0

        fun enqueueMarked() {
            for (position in marks.indices) if (marks[position] != 0) queue[queued++] = position
        }

        fun mark(position: Int, mark: Int) {
            if (position < 0 || marks[position] != 0) return
            marks[position] = mark
            queue[queued++] = position
        }

        fun run(followsWeak: Boolean, markFrom: (Int) -> Int) {
            var next = 0
            while (next < queued) {
                val position = queue[next++]
                val mark = markFrom(position)
                var cursor = firstReference[position]
                var reference = references[cursor]
                while (reference != 0) {
                    if (reference > 0 || followsWeak) mark(abs(reference) - 1, mark)
                    reference = references[++cursor]
                }
            }
        }
    }
}
