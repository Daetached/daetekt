package dev.detekt.core.settings

import com.intellij.openapi.Disposable
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.analysis.api.KaPlatformInterface
import org.jetbrains.kotlin.analysis.api.platform.java.KotlinJavaModuleAccessibilityChecker
import org.jetbrains.kotlin.analysis.api.platform.java.KotlinJavaModuleAnnotationsProvider
import org.jetbrains.kotlin.cli.common.arguments.K2JVMCompilerArguments
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreApplicationEnvironment
import org.jetbrains.kotlin.config.CompilerConfiguration
//? if >=2.5.20 {
import org.jetbrains.kotlin.cli.common.arguments.ArgumentParseDiagnostic
//?} else {
/*import org.jetbrains.kotlin.analysis.api.platform.packages.KotlinPackagePartProviderFactory
import org.jetbrains.kotlin.cli.common.arguments.validateArguments
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
*///?}

//? if >=2.5.20 {
@OptIn(CoreEnvironmentDeprecation::class)
internal fun currentApplication(): KotlinCoreApplicationEnvironment? = KotlinCoreApplicationEnvironment.instance

@OptIn(CoreEnvironmentDeprecation::class)
@Suppress("UnusedParameter")
internal fun openApplication(
    owner: Disposable,
    configuration: CompilerConfiguration,
): KotlinCoreApplicationEnvironment = KotlinCoreApplicationEnvironment.getOrCreateApplicationEnvironment(owner)

@OptIn(KaPlatformInterface::class)
internal val servicesToGuard: List<Class<out Any>> = listOf(
    KotlinJavaModuleAccessibilityChecker::class.java,
    KotlinJavaModuleAnnotationsProvider::class.java,
)

internal fun findError(arguments: K2JVMCompilerArguments): String? =
    arguments.diagnostics.firstOrNull { it.isFatal }?.message()

private fun ArgumentParseDiagnostic.message(): String =
    when (this) {
        is ArgumentParseDiagnostic.ArgfileError -> message

        is ArgumentParseDiagnostic.ArgumentWithoutValue -> "No value passed for argument $argument"

        is ArgumentParseDiagnostic.BooleanArgumentWithIncorrectValue ->
            "No value expected for boolean argument ${argument.substringBefore(':')}. Please remove the value: $argument"

        is ArgumentParseDiagnostic.BooleanLanguageFeatureArgumentWithValue ->
            "No value expected for language feature argument $argument"

        is ArgumentParseDiagnostic.StringLanguageFeatureArgumentWithIncorrectValue ->
            "Incorrect value '$value' for $argument. Allowed values: ${allowedValues.joinToString()}"

        is ArgumentParseDiagnostic.InvalidArgument -> "Invalid argument: $argument"

        is ArgumentParseDiagnostic.UnknownExtraFlag,
        is ArgumentParseDiagnostic.ExtraArgumentInObsoleteForm,
        is ArgumentParseDiagnostic.ArgumentWithDeprecatedName,
        is ArgumentParseDiagnostic.InternalArgumentError,
        is ArgumentParseDiagnostic.InternalArgumentWarning,
        -> "Invalid compiler arguments: ${this::class.simpleName}"
    }
//?} else {
/*@OptIn(CoreEnvironmentDeprecation::class)
internal fun currentApplication(): KotlinCoreApplicationEnvironment? = KotlinCoreEnvironment.applicationEnvironment

@OptIn(CoreEnvironmentDeprecation::class)
internal fun openApplication(
    owner: Disposable,
    configuration: CompilerConfiguration,
): KotlinCoreApplicationEnvironment = KotlinCoreEnvironment.getOrCreateApplicationEnvironment(owner, configuration)

@OptIn(KaPlatformInterface::class)
internal val servicesToGuard: List<Class<out Any>> = listOf(
    KotlinPackagePartProviderFactory::class.java,
    KotlinJavaModuleAccessibilityChecker::class.java,
    KotlinJavaModuleAnnotationsProvider::class.java,
)

internal fun findError(arguments: K2JVMCompilerArguments): String? = validateArguments(arguments.errors)
*///?}
