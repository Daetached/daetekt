package dev.detekt.core.cache

import dev.detekt.api.Issue
import dev.detekt.api.Severity
import dev.detekt.api.SourceLocation
import dev.detekt.api.TextLocation
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readBytes

internal class StoredIssue(
    val rule: String,
    val severity: Severity,
    val message: String,
    val suppressReasons: List<String>,
    val entities: List<Issue.Entity>,
)

internal class CachedFile(
    val content: String,
    val sourceKey: String,
    val facts: SourceFacts,
    val issues: List<StoredIssue>?,
)

internal class CacheContent(
    val fingerprint: String,
    val states: Map<String, FileState>,
    val classes: Map<String, ClassEntry>,
    val files: Map<String, CachedFile>,
)

internal object CacheStore {
    private const val FORMAT = 0x64746b01

    fun read(path: Path): CacheContent? {
        if (!path.exists()) return null
        return try {
            val input = DataInputStream(ByteArrayInputStream(path.readBytes()))
            if (input.readInt() == FORMAT) CacheReader(input).content() else null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        } catch (_: NegativeArraySizeException) {
            null
        }
    }

    fun write(path: Path, content: CacheContent) {
        val writer = CacheWriter()
        writer.content(content)
        val directory = path.toAbsolutePath().parent.createDirectories()
        val partial = Files.createTempFile(directory, "detekt-cache", ".part")
        try {
            DataOutputStream(Files.newOutputStream(partial).buffered()).use { output ->
                output.writeInt(FORMAT)
                writer.writeTo(output)
            }
            Files.move(partial, path, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(partial)
        }
    }
}

private class CacheWriter {
    private val strings = LinkedHashMap<String, Int>()
    private val body = ByteArrayOutputStream()
    private val output = DataOutputStream(body)

    fun writeTo(target: DataOutputStream) {
        target.writeInt(strings.size)
        strings.keys.forEach { value ->
            val bytes = value.toByteArray()
            target.writeInt(bytes.size)
            target.write(bytes)
        }
        body.writeTo(target)
    }

    fun content(content: CacheContent) {
        string(content.fingerprint)
        map(content.states) { state ->
            output.writeLong(state.size)
            output.writeLong(state.modified)
            string(state.digest)
        }
        map(content.classes) { entry ->
            output.writeLong(entry.size)
            output.writeLong(entry.modified)
            string(entry.sourceKey)
            optional(entry.pieces, ::pieces)
        }
        map(content.files) { file ->
            string(file.content)
            string(file.sourceKey)
            pieces(file.facts.declared.visible)
            pieces(file.facts.declared.hidden)
            list(file.facts.words, ::string)
            optional(file.issues) { issues -> list(issues, ::issue) }
        }
    }

    private fun pieces(pieces: Map<String, Piece>) {
        map(pieces) { piece ->
            string(piece.digest)
            list(piece.mentions, ::string)
            list(piece.supers, ::string)
            output.writeBoolean(piece.sealed)
        }
    }

    private fun issue(issue: StoredIssue) {
        string(issue.rule)
        string(issue.severity.name)
        string(issue.message)
        list(issue.suppressReasons, ::string)
        list(issue.entities, ::entity)
    }

    private fun entity(entity: Issue.Entity) {
        string(entity.signature)
        val location = entity.location
        listOf(location.source, location.endSource).forEach {
            output.writeInt(it.line)
            output.writeInt(it.column)
        }
        output.writeInt(location.text.start)
        output.writeInt(location.text.end)
        string(location.path.invariantSeparatorsPathString)
    }

    private fun string(value: String) {
        output.writeInt(strings.getOrPut(value) { strings.size })
    }

    private fun <T> list(values: Collection<T>, write: (T) -> Unit) {
        output.writeInt(values.size)
        values.forEach(write)
    }

    private fun <T> map(values: Map<String, T>, write: (T) -> Unit) {
        output.writeInt(values.size)
        values.forEach { (key, value) ->
            string(key)
            write(value)
        }
    }

    private fun <T : Any> optional(value: T?, write: (T) -> Unit) {
        output.writeBoolean(value != null)
        if (value != null) write(value)
    }
}

private class CacheReader(private val input: DataInputStream) {
    private val strings: List<String> = List(input.readInt()) {
        val bytes = ByteArray(input.readInt())
        input.readFully(bytes)
        String(bytes)
    }

    fun content(): CacheContent =
        CacheContent(
            fingerprint = string(),
            states = map { FileState(input.readLong(), input.readLong(), string()) },
            classes = map { ClassEntry(input.readLong(), input.readLong(), string(), optional(::pieces)) },
            files = map {
                CachedFile(
                    content = string(),
                    sourceKey = string(),
                    facts = SourceFacts(Declared(pieces(), pieces()), set()),
                    issues = optional { list(::issue) },
                )
            },
        )

    private fun pieces(): Map<String, Piece> = map { Piece(string(), set(), set(), input.readBoolean()) }

    private fun issue(): StoredIssue =
        StoredIssue(string(), Severity.valueOf(string()), string(), list(::string), list(::entity))

    private fun entity(): Issue.Entity =
        Issue.Entity(
            string(),
            Issue.Location(
                source = SourceLocation(input.readInt(), input.readInt()),
                endSource = SourceLocation(input.readInt(), input.readInt()),
                text = TextLocation(input.readInt(), input.readInt()),
                path = Path(string()),
            ),
        )

    private fun string(): String = strings[input.readInt()]

    private fun <T> list(read: () -> T): List<T> = List(input.readInt()) { read() }

    private fun set(): Set<String> {
        val size = input.readInt()
        return HashSet<String>(size * 2).apply { repeat(size) { add(string()) } }
    }

    private fun <T> map(read: () -> T): Map<String, T> {
        val size = input.readInt()
        return HashMap<String, T>(size * 2).apply { repeat(size) { put(string(), read()) } }
    }

    private fun <T : Any> optional(read: () -> T): T? = if (input.readBoolean()) read() else null
}
