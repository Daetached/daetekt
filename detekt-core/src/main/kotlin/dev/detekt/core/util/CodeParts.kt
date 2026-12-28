package dev.detekt.core.util

private const val LIBRARY_CLASSES = "compiler: library classes"
private const val RESOLVING = "compiler: resolving code"
private const val PARSING = "parsing"
private const val STUBS = "stubs"
private const val FILES = "files and jars"
private const val SYNTAX_TREES = "syntax trees"
private const val GRADLE = "Gradle"

private val partsByPrefix = listOf(
    "org.jetbrains.kotlin.fir.analysis." to "compiler: checks",
    "org.jetbrains.kotlin.fir.resolve." to RESOLVING,
    "org.jetbrains.kotlin.resolve." to RESOLVING,
    "org.jetbrains.kotlin.fir.scopes." to RESOLVING,
    "org.jetbrains.kotlin.fir.deserialization." to LIBRARY_CLASSES,
    "org.jetbrains.kotlin.fir.java." to LIBRARY_CLASSES,
    "org.jetbrains.kotlin.load." to LIBRARY_CLASSES,
    "org.jetbrains.kotlin.metadata." to LIBRARY_CLASSES,
    "org.jetbrains.kotlin.serialization." to LIBRARY_CLASSES,
    "org.jetbrains.kotlin.fir." to "compiler: code model",
    "org.jetbrains.kotlin.analysis." to "compiler: session caches",
    "org.jetbrains.kotlin.parsing." to PARSING,
    "org.jetbrains.kotlin.lexer." to PARSING,
    "com.intellij.lang." to PARSING,
    "com.intellij.lexer." to PARSING,
    "org.jetbrains.kotlin.psi.stubs." to STUBS,
    "com.intellij.psi.stubs." to STUBS,
    "com.intellij.openapi.vfs." to FILES,
    "org.jetbrains.kotlin.psi." to SYNTAX_TREES,
    "org.jetbrains.kotlin.kdoc." to SYNTAX_TREES,
    "com.intellij.psi." to SYNTAX_TREES,
    "com.intellij.extapi.psi." to SYNTAX_TREES,
    "io.github.ktlint." to "ktlint rules",
    "dev.detekt.core.settings." to FILES,
    "dev.detekt.core.cache." to "result cache",
    "dev.detekt.core." to "detekt engine",
    "dev.detekt." to "detekt rules",
    "org.jetbrains.kotlin." to "compiler: other",
    "com.intellij." to "IntelliJ platform",
    "org.gradle." to GRADLE,
    "org.codehaus.groovy." to GRADLE,
)

private val sharedPrefixes = listOf(
    "java.",
    "javax.",
    "jdk.",
    "sun.",
    "com.sun.",
    "kotlin.",
    "kotlinx.",
    "it.unimi.",
    "com.google.common.",
    "com.github.benmanes.",
    "com.intellij.util.",
    "com.intellij.openapi.util.",
    "org.jetbrains.kotlin.utils.",
)

internal fun isShared(className: String): Boolean =
    className.startsWith("[") || sharedPrefixes.any { className.startsWith(it) }

internal fun partOf(className: String): String =
    partsByPrefix.firstOrNull { (prefix, _) -> className.startsWith(prefix) }?.second ?: "other code"
