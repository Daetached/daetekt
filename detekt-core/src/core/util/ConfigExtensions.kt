package dev.detekt.core.util

import dev.detekt.api.Config
import dev.detekt.api.valueOrDefault
import dev.detekt.core.absolutePath
import dev.detekt.utils.PathFilters
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.relativeTo

internal fun Config.isActiveOrDefault(default: Boolean): Boolean = valueOrDefault(Config.ACTIVE_KEY, default)

internal fun Config.pathFilters(): PathFilters? = createPathFilters()

internal fun KtFile.pathRelativeTo(basePath: Path): Path = Path(".", absolutePath().relativeTo(basePath).toString())

private fun Config.createPathFilters(): PathFilters? {
    val includes = valueOrDefault(Config.INCLUDES_KEY, emptyList<String>())
    val excludes = valueOrDefault(Config.EXCLUDES_KEY, emptyList<String>())
    return PathFilters.of(includes, excludes)
}

internal class PathFilterPool {
    private val known = HashMap<List<List<String>>, PathFilters?>()

    fun of(config: Config): PathFilters? {
        val globs = listOf(Config.INCLUDES_KEY, Config.EXCLUDES_KEY)
            .map { config.valueOrDefault(it, emptyList<String>()) }
        return known.getOrPut(globs) { config.pathFilters() }
    }
}

internal fun String.indentCompat(indent: Int): String {
    val spaces = " ".repeat(indent)
    return this.lines().joinToString("\n") { spaces + it }
}
