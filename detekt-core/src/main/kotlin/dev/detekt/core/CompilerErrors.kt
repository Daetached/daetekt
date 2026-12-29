package dev.detekt.core

import dev.detekt.core.cache.ResultCache
import dev.detekt.core.parser.DetektMessageCollector
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.diagnostics.KaDiagnosticCheckerKind
import org.jetbrains.kotlin.analysis.api.diagnostics.KaSeverity
import org.jetbrains.kotlin.analysis.api.diagnostics.diagnostics
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageLocationWithRange
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.diagnostics.PsiDiagnosticUtils
import org.jetbrains.kotlin.psi.KtFile
import java.util.concurrent.ConcurrentHashMap

internal class CompilerErrors(private val settings: ProcessingSettings, private val cache: ResultCache?) {
    private val found = ConcurrentHashMap<String, List<CompilerError>>()

    fun check(file: KtFile) {
        if (cache?.reuses(file) == true) return
        val errors = errorsIn(file)
        if (errors.isEmpty()) return
        cache?.recordCompilerError(file)
        found[file.virtualFilePath] = errors
    }

    fun report(files: List<KtFile>) {
        val collector = DetektMessageCollector(
            minSeverity = CompilerMessageSeverity.ERROR,
            debugPrinter = settings::debug,
            warningPrinter = settings::info,
            isDebugEnabled = settings.spec.loggingSpec.debug
        )
        files.flatMap { found[it.virtualFilePath].orEmpty() }
            .forEach { collector.report(CompilerMessageSeverity.ERROR, it.message, it.location) }
        collector.printIssuesCountIfAny()
    }

    private class CompilerError(val message: String, val location: CompilerMessageSourceLocation?)

    @OptIn(KaExperimentalApi::class)
    private fun errorsIn(file: KtFile): List<CompilerError> =
        analyze(file) {
            file.diagnostics()
                .withCheckers(KaDiagnosticCheckerKind.COMMON)
                .filter { it.severity == KaSeverity.ERROR }
                .map { diagnostic ->
                    val document = diagnostic.psi.containingFile.viewProvider.document
                    val range = diagnostic.psi.textRange
                    val start = PsiDiagnosticUtils.offsetToLineAndColumn(document, range.startOffset)
                    val end = PsiDiagnosticUtils.offsetToLineAndColumn(document, range.endOffset)

                    val location = CompilerMessageLocationWithRange.create(
                        diagnostic.psi.containingFile.virtualFile.path,
                        start.line,
                        start.column,
                        end.line,
                        end.column,
                        start.lineContent
                    )
                    CompilerError(diagnostic.defaultMessage, location)
                }
                .toList()
        }
}
