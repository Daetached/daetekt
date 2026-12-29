package dev.detekt.core.cache

import org.jetbrains.org.objectweb.asm.AnnotationVisitor
import org.jetbrains.org.objectweb.asm.ClassReader
import org.jetbrains.org.objectweb.asm.ClassVisitor
import org.jetbrains.org.objectweb.asm.FieldVisitor
import org.jetbrains.org.objectweb.asm.MethodVisitor
import org.jetbrains.org.objectweb.asm.Opcodes
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap

internal class ClassEntry(val size: Long, val modified: Long, val sourceKey: String, val pieces: Map<String, Piece>?) {
    val declared: Declared = Declared(pieces.orEmpty())
}

internal class ClassFacts(val sourceKey: String, val pieces: Map<String, Piece>)

internal fun scanClasses(
    directories: List<File>,
    known: Map<String, ClassEntry>,
    analyzedSources: Set<String>,
): Map<String, ClassEntry> {
    val entries = ConcurrentHashMap<String, ClassEntry>()
    val found = directories.flatMapIndexed { index, directory -> classFilesIn(index, directory) }
    found.parallelStream().forEach { file ->
        val earlier = known[file.key]?.takeIf { it.size == file.size && it.modified == file.modified }
        entries[file.key] = file.entry(earlier, analyzedSources)
    }
    return entries
}

private class ClassFile(val key: String, val path: Path, val size: Long, val modified: Long) {

    fun entry(earlier: ClassEntry?, analyzedSources: Set<String>): ClassEntry =
        when {
            earlier == null -> read(analyzedSources)
            earlier.sourceKey in analyzedSources -> ClassEntry(size, modified, earlier.sourceKey, null)
            earlier.pieces == null -> read(analyzedSources)
            else -> earlier
        }

    private fun read(analyzedSources: Set<String>): ClassEntry {
        val facts = classFactsOf(Files.readAllBytes(path))
        return ClassEntry(size, modified, facts.sourceKey, facts.pieces.takeIf { facts.sourceKey !in analyzedSources })
    }
}

private fun classFilesIn(index: Int, directory: File): List<ClassFile> {
    val root = directory.toPath()
    val files = ArrayList<ClassFile>()
    val visitor = object : SimpleFileVisitor<Path>() {
        override fun visitFile(path: Path, attributes: BasicFileAttributes): FileVisitResult {
            if (path.toString().endsWith(".class")) {
                val key = "$index:${root.relativize(path).toString().replace('\\', '/')}"
                files += ClassFile(key, path, attributes.size(), attributes.lastModifiedTime().toMillis())
            }
            return FileVisitResult.CONTINUE
        }

        override fun visitFileFailed(path: Path, error: IOException): FileVisitResult = FileVisitResult.CONTINUE
    }
    Files.walkFileTree(root, visitor)
    return files
}

private val localClassName = Regex(".*\\$\\d.*")
private val typeName = Regex("L([\\w/$]+)")
private val accessorName = Regex("(?:get|set|is)([A-Z].*)")

internal fun classFactsOf(bytes: ByteArray): ClassFacts {
    val reader = ClassReader(bytes)
    val collector = ClassFactsCollector()
    reader.accept(collector, ClassReader.SKIP_CODE or ClassReader.SKIP_FRAMES)
    val sourceKey = "${reader.className.substringBeforeLast('/', "")}/${collector.source}"
    if (localClassName.matches(reader.className)) return ClassFacts(sourceKey, emptyMap())
    val piece = collector.piece()
    val names = collector.members + reader.className.simpleClassName()
    return ClassFacts(sourceKey, names.associateWith { piece })
}

private fun String.simpleClassName(): String = substringAfterLast('/').substringAfterLast('$')

private class ClassFactsCollector : ClassVisitor(Opcodes.API_VERSION) {
    var source: String = ""
        private set
    val members = HashSet<String>()
    private val text = StringBuilder()
    private val supers = HashSet<String>()

    fun piece(): Piece =
        Piece(
            digest = digestOf(text.toString()),
            mentions = typeName.findAll(text).mapTo(HashSet()) { it.groupValues[1].simpleClassName() } + supers,
            supers = supers,
        )

    override fun visit(
        version: Int,
        access: Int,
        name: String,
        signature: String?,
        superName: String?,
        interfaces: Array<out String>?,
    ) {
        supers += (listOfNotNull(superName) + interfaces.orEmpty()).map { it.simpleClassName() }
        text.append(access).append(name).append(signature).append(superName).append(interfaces?.toList())
    }

    override fun visitSource(source: String?, debug: String?) {
        this.source = source.orEmpty()
    }

    override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor = readAnnotation(descriptor)

    override fun visitField(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        value: Any?,
    ): FieldVisitor? {
        if (access.isUnseen()) return null
        add(access, name, descriptor, signature)
        text.append(value)
        return object : FieldVisitor(Opcodes.API_VERSION) {
            override fun visitAnnotation(descriptor: String, visible: Boolean) = readAnnotation(descriptor)
        }
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?,
    ): MethodVisitor? {
        if (access.isUnseen()) return null
        add(access, name, descriptor, signature)
        return object : MethodVisitor(Opcodes.API_VERSION) {
            override fun visitAnnotation(descriptor: String, visible: Boolean) = readAnnotation(descriptor)

            override fun visitParameterAnnotation(parameter: Int, descriptor: String, visible: Boolean) =
                readAnnotation("$parameter$descriptor")
        }
    }

    private fun add(access: Int, name: String, descriptor: String, signature: String?) {
        members += name
        accessorName.matchEntire(name)?.let { members += it.groupValues[1].replaceFirstChar(Char::lowercaseChar) }
        text.append('|').append(access).append(name).append(descriptor).append(signature)
    }

    private fun readAnnotation(descriptor: String): AnnotationVisitor {
        text.append('@').append(descriptor)
        return AnnotationValues(text)
    }

    private fun Int.isUnseen(): Boolean = this and (Opcodes.ACC_PRIVATE or Opcodes.ACC_SYNTHETIC) != 0
}

private class AnnotationValues(private val text: StringBuilder) : AnnotationVisitor(Opcodes.API_VERSION) {

    override fun visit(name: String?, value: Any) {
        text.append(name).append('=').append(if (value is IntArray) value.contentToString() else value)
    }

    override fun visitEnum(name: String?, descriptor: String, value: String) {
        text.append(name).append('=').append(descriptor).append(value)
    }

    override fun visitAnnotation(name: String?, descriptor: String): AnnotationVisitor {
        text.append(name).append('@').append(descriptor)
        return this
    }

    override fun visitArray(name: String?): AnnotationVisitor {
        text.append(name).append("[]")
        return this
    }
}
