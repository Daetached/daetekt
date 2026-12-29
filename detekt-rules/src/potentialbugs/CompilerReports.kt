package dev.detekt.rules.potentialbugs

import com.intellij.psi.PsiElement
import dev.detekt.api.internal.SubtreeIndex
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.diagnostics.KaDiagnosticCheckerKind
import org.jetbrains.kotlin.analysis.api.diagnostics.diagnostics
import org.jetbrains.kotlin.analysis.api.fir.diagnostics.KaFirDiagnostic
import org.jetbrains.kotlin.analysis.api.fir.diagnostics.KaUnstableDiagnosticApi
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.psi.KtFile

/** The elements of a file that the compiler warns about, collected once for all rules that report such an element. */
@OptIn(KaExperimentalApi::class, KaUnstableDiagnosticApi::class)
internal class CompilerReports private constructor(file: KtFile) {
    val deprecations = HashMap<PsiElement, String>()
    val impossibleCasts = HashSet<PsiElement>()
    val unnecessaryNotNullOperators = HashSet<PsiElement>()
    val unnecessarySafeCalls = HashSet<PsiElement>()

    init {
        analyze(file) {
            file.diagnostics().withCheckers(KaDiagnosticCheckerKind.COMMON).forEach { diagnostic ->
                when (diagnostic) {
                    is KaFirDiagnostic.Deprecation -> deprecations.putIfAbsent(diagnostic.psi, diagnostic.message)
                    is KaFirDiagnostic.CastNeverSucceeds -> impossibleCasts += diagnostic.psi
                    is KaFirDiagnostic.UnnecessaryNotNullAssertion -> unnecessaryNotNullOperators += diagnostic.psi
                    is KaFirDiagnostic.UnnecessarySafeCall -> unnecessarySafeCalls += diagnostic.psi
                }
            }
        }
    }

    companion object {
        fun of(file: KtFile): Lazy<CompilerReports> =
            lazy(LazyThreadSafetyMode.NONE) {
                SubtreeIndex.oncePerFile(file, CompilerReports::class.java) { CompilerReports(file) }
            }
    }
}
