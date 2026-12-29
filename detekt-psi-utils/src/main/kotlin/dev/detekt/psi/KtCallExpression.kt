package dev.detekt.psi

import org.jetbrains.kotlin.analysis.api.components.resolveToCall
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression

fun KtCallExpression.isCalling(callableId: CallableId): Boolean = isCalling(listOf(callableId))

fun KtCallExpression.isCalling(callableIds: List<CallableId>): Boolean =
    canBeNamed(callableIds) &&
        analyze(this) {
            resolveToCall()?.singleFunctionCallOrNull()?.symbol?.callableId in callableIds
        }

private fun KtCallExpression.canBeNamed(callableIds: List<CallableId>): Boolean {
    val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return true
    val isKnownName = callableIds.any { id -> id.callableName.asString().let { it == name || it == "invoke" } }
    return isKnownName || containingKtFile.hasImportAlias(name)
}

fun KtCallExpression.isCallingWithNonNullCheckArgument(callableId: CallableId): Boolean {
    val argument = valueArguments.firstOrNull()?.getArgumentExpression() as? KtBinaryExpression ?: return false
    return argument.isNonNullCheck() && isCalling(callableId)
}
