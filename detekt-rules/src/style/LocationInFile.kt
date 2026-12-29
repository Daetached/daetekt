package dev.detekt.rules.style

import dev.detekt.api.Location
import dev.detekt.api.SourceLocation
import dev.detekt.api.TextLocation
import dev.detekt.psi.absolutePath
import org.jetbrains.kotlin.diagnostics.PsiDiagnosticUtils
import org.jetbrains.kotlin.psi.KtFile

internal fun KtFile.locationOf(startOffset: Int, endOffset: Int): Location {
    val document = viewProvider.document
    val start = PsiDiagnosticUtils.offsetToLineAndColumn(document, startOffset)
    val end = PsiDiagnosticUtils.offsetToLineAndColumn(document, endOffset)
    return Location(
        source = SourceLocation(start.line, start.column),
        endSource = SourceLocation(end.line, end.column),
        text = TextLocation(startOffset, endOffset),
        path = absolutePath(),
    )
}
