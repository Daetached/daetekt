package dev.detekt.psi

import java.net.URL

private val whiteSpace = "\\s+".toRegex()

private val markdownUrl: Regex by lazy {
    val urlNonCapturingRegex = """(?:(?!\s).)+"""
    val markdownUrlTitleRegexStrWithBraces = """\([^\(\\\n]*(?:\\.[^\)\\\n]*)*\)"""
    // Below regex works for both " and ' by using captured group \1
    // It uses negative lookahead to use captured group \1 as to exclude it
    val markdownUrlTitleRegexStrWithSingleOrDoubleQuotes = """(["'])(?:(?!(?:\1|\\)).)*(?:\\.(?:(?!(?:\1|\\)).)*)*\1"""
    val markdownUrlTitleRegex =
        """(?:$markdownUrlTitleRegexStrWithSingleOrDoubleQuotes|$markdownUrlTitleRegexStrWithBraces)"""
    """\[.+\]\($urlNonCapturingRegex(?:\s+$markdownUrlTitleRegex)?\s*\)[.,]?$""".toRegex()
}

private val kotlinReferenceUrl = """\[[\w|\.]*\][.,]?$""".toRegex()

fun String.lastArgumentMatchesUrl(): Boolean {
    val lastArgument = trimEnd().split(whiteSpace).last()
    return runCatching {
        @Suppress("DEPRECATION")
        URL(lastArgument).toURI()
    }.isSuccess
}

fun String.lastArgumentMatchesMarkdownUrlSyntax(): Boolean = trimEnd().contains(markdownUrl)

fun String.lastArgumentMatchesKotlinReferenceUrlSyntax(): Boolean = trimEnd().contains(kotlinReferenceUrl)
