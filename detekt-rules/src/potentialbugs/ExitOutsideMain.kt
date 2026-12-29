package dev.detekt.rules.potentialbugs

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.psi.isCalling
import dev.detekt.psi.isMainFunction
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

/**
 * Reports the usage of `System.exit()`, `Runtime.exit()`, `Runtime.halt()` and Kotlin's `exitProcess()`
 * when used outside the `main` function.
 * This makes code more difficult to test, causes unexpected behaviour on Android, and is a poor way to signal a
 * failure in the program. In almost all cases it is more appropriate to throw an exception.
 *
 * <noncompliant>
 * fun randomFunction() {
 *     val result = doWork()
 *     if (result == FAILURE) {
 *         exitProcess(2)
 *     } else {
 *         exitProcess(0)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun main() {
 *     val result = doWork()
 *     if (result == FAILURE) {
 *         exitProcess(2)
 *     } else {
 *         exitProcess(0)
 *     }
 * }
 * </compliant>
 *
 */
class ExitOutsideMain(config: Config) :
    Rule(
        config,
        "Do not directly exit the process outside the `main` function. Throw an exception instead."
    ),
    RequiresAnalysisApi {

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)

        if (!expression.isCalling(exitCalls)) return
        if (expression.getStrictParentOfType<KtNamedFunction>()?.isMainFunction() == true) return
        report(Finding(Entity.from(expression), description))
    }

    companion object {
        private val exitCalls = listOf(
            CallableId(FqName("kotlin.system"), Name.identifier("exitProcess")),
            CallableId(ClassId.fromString("java/lang/System"), Name.identifier("exit")),
            CallableId(ClassId.fromString("java/lang/Runtime"), Name.identifier("exit")),
            CallableId(ClassId.fromString("java/lang/Runtime"), Name.identifier("halt")),
        )
    }
}
