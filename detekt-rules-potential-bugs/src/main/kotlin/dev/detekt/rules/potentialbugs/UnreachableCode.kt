package dev.detekt.rules.potentialbugs

import com.intellij.psi.PsiElement
import dev.detekt.api.ActiveByDefault
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.diagnostics.KaDiagnosticCheckerKind
import org.jetbrains.kotlin.analysis.api.diagnostics.diagnostics
import org.jetbrains.kotlin.analysis.api.fir.diagnostics.KaFirDiagnostic
import org.jetbrains.kotlin.analysis.api.fir.diagnostics.KaUnstableDiagnosticApi
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile

/**
 * Reports unreachable code.
 * Code can be unreachable because it is behind return, throw, continue or break expressions.
 * This unreachable code should be removed as it serves no purpose.
 *
 * <noncompliant>
 * for (i in 1..2) {
 *     break
 *     println() // unreachable
 * }
 *
 * throw IllegalArgumentException()
 * println() // unreachable
 *
 * fun f() {
 *     return
 *     println() // unreachable
 * }
 * </noncompliant>
 */
@ActiveByDefault(since = "1.0.0")
class UnreachableCode(config: Config) :
    Rule(
        config,
        "Unreachable code detected. This code should be removed."
    ),
    RequiresAnalysisApi {

    private var unreachable: Set<PsiElement> = emptySet()

    @OptIn(KaExperimentalApi::class, KaUnstableDiagnosticApi::class)
    override fun preVisit(root: KtFile) {
        unreachable = analyze(root) {
            root.diagnostics()
                .withCheckers(KaDiagnosticCheckerKind.COMMON, KaDiagnosticCheckerKind.EXTENDED)
                .filter { it is KaFirDiagnostic.UnreachableCode || it is KaFirDiagnostic.UselessElvis }
                .mapTo(HashSet()) { it.psi }
        }
    }

    override fun visitExpression(expression: KtExpression) {
        super.visitExpression(expression)

        if (expression in unreachable) {
            report(
                Finding(
                    Entity.from(expression),
                    "This expression is unreachable code which should either be used or removed."
                )
            )
        }
    }
}
