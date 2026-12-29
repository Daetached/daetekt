package dev.detekt.psi

import com.intellij.openapi.util.Key
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.UserDataProperty

private class ImportAliases(val stamp: Long, val names: Set<String>)

private var KtFile.importAliases: ImportAliases? by UserDataProperty(Key("detekt.importAliases"))

internal fun KtFile.hasImportAlias(name: String): Boolean {
    val stamp = modificationStamp
    val known = importAliases?.takeIf { it.stamp == stamp }
        ?: ImportAliases(stamp, importDirectives.mapNotNullTo(HashSet()) { it.aliasName }).also { importAliases = it }
    return name in known.names
}
