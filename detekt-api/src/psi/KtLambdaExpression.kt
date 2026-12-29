package dev.detekt.psi

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.resolveSuccessfulSymbol
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.analysis.api.symbols.symbol
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

context(_: KaSession)
fun KtLambdaExpression.firstParameterOrNull(): KaValueParameterSymbol? =
    functionLiteral.symbol.valueParameters.singleOrNull()

fun KtLambdaExpression.hasImplicitParameter(): Boolean =
    if (valueParameters.isNotEmpty()) {
        false
    } else {
        analyze(this) { firstParameterOrNull() != null }
    }

fun KtLambdaExpression.hasImplicitParameterReference(): Boolean {
    if (valueParameters.isNotEmpty()) return false
    val references = collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "it" }
    if (references.isEmpty()) return false
    return analyze(this) {
        val implicitParameter = functionLiteral.symbol.valueParameters.singleOrNull()
        implicitParameter != null &&
            references.any {
                @OptIn(KaExperimentalApi::class)
                it.resolveSuccessfulSymbol() == implicitParameter
            }
    }
}
