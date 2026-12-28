package dev.detekt.core.cache

internal class NameChanges(private val before: Map<String, Declared>, private val after: Map<String, Declared>) {
    private val changed = HashSet<String>()
    private val changedHidden = HashSet<Name>()
    private val pending = ArrayDeque<Name>()

    private val users: Map<String, List<Name>> by lazy {
        val byMention = HashMap<String, MutableList<Name>>()
        after.forEach { (owner, declared) ->
            declared.forEachPiece { name, piece, isHidden ->
                val user = Name(owner, name, isHidden)
                piece.mentions.forEach { byMention.getOrPut(it, ::ArrayList) += user }
            }
        }
        byMention
    }

    private val sealedNames: Set<String> by lazy {
        val names = HashSet<String>()
        (before.values + after.values).forEach { declared ->
            declared.forEachPiece { name, piece, _ -> if (piece.sealed) names += name }
        }
        names
    }

    fun names(): Set<String> {
        (before.keys + after.keys).filter { before[it] !== after[it] }.forEach { owner ->
            compare(owner, before[owner]?.visible.orEmpty(), after[owner]?.visible.orEmpty(), false)
            compare(owner, before[owner]?.hidden.orEmpty(), after[owner]?.hidden.orEmpty(), true)
        }
        while (pending.isNotEmpty()) {
            val next = pending.removeFirst()
            users[next.name].orEmpty().forEach { user ->
                if (!next.isHidden || user.owner == next.owner) mark(user)
            }
        }
        return changed
    }

    private fun compare(owner: String, old: Map<String, Piece>, new: Map<String, Piece>, isHidden: Boolean) {
        (old.keys + new.keys).filter { old[it]?.digest != new[it]?.digest }.forEach { name ->
            mark(Name(owner, name, isHidden))
            val supers = old[name]?.supers.orEmpty() + new[name]?.supers.orEmpty()
            supers.filter { it in sealedNames }.forEach { mark(Name(owner, it, false)) }
        }
    }

    private fun mark(name: Name) {
        val isNew = if (name.isHidden) changedHidden.add(name) else changed.add(name.name)
        if (isNew) pending += name
    }

    private data class Name(val owner: String, val name: String, val isHidden: Boolean)
}

private inline fun Declared.forEachPiece(action: (String, Piece, Boolean) -> Unit) {
    visible.forEach { (name, piece) -> action(name, piece, false) }
    hidden.forEach { (name, piece) -> action(name, piece, true) }
}

private val namesUsedWithoutMention: Set<String> = setOf(
    "compareTo",
    "contains",
    "dec",
    "div",
    "divAssign",
    "get",
    "getValue",
    "hasNext",
    "inc",
    "invoke",
    "iterator",
    "minus",
    "minusAssign",
    "next",
    "not",
    "plus",
    "plusAssign",
    "provideDelegate",
    "rangeTo",
    "rangeUntil",
    "rem",
    "remAssign",
    "set",
    "setValue",
    "times",
    "timesAssign",
    "unaryMinus",
    "unaryPlus",
)

private val componentName = Regex("component\\d+")

internal fun isUsedWithoutMention(name: String): Boolean =
    name in namesUsedWithoutMention || componentName.matches(name)
