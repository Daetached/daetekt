package dev.detekt.core.settings

import com.intellij.openapi.progress.ProgressManager
import dev.detekt.core.createProcessingSettings
import dev.detekt.tooling.api.AnalysisMode
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.analysis.api.KaImplementationDetail
import org.jetbrains.kotlin.analysis.low.level.api.fir.api.getOrBuildFirFile
import org.jetbrains.kotlin.config.LanguageFeature
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirResolvePhase
import org.jetbrains.kotlin.fir.declarations.resolvePhase
import org.jetbrains.kotlin.psi.KtFile
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class ResolvedBodiesSpec {

    @Test
    fun `resolves every declaration of a file, also in nested classes`(@TempDir dir: Path) {
        val source = dir.resolve("Nested.kt")
        source.writeText(
            """
                val top = listOf(1).map { it + 1 }

                class Outer(val size: Int) {
                    val doubled = size * 2

                    fun sum(): Int {
                        val first = doubled
                        return first + top.size
                    }

                    class Inner {
                        fun name(): String {
                            val text = "inner"
                            return text.uppercase()
                        }
                    }
                }
            """.trimIndent()
        )

        createProcessingSettings(source) { project { analysisMode = AnalysisMode.Full } }.use { settings ->
            val file = settings.ktFiles.single()

            file.resolveBodies()

            assertThat(file.phases()).hasSizeGreaterThan(5).containsOnly(FirResolvePhase.BODY_RESOLVE)
            assertThat(ProgressManager.getInstance()).isSameAs(NeverCanceled)
        }
    }

    @Test
    fun `knows the same language features as the original settings`() {
        val original = LanguageVersionSettingsImpl(
            LanguageVersionSettingsImpl.DEFAULT.languageVersion,
            LanguageVersionSettingsImpl.DEFAULT.apiVersion,
            specificFeatures = mapOf(LanguageFeature.LateinitVals to LanguageFeature.State.ENABLED)
        )

        val known = KnownFeatures(original)

        assertThat(LanguageFeature.entries.filter(known::supportsFeature))
            .isEqualTo(LanguageFeature.entries.filter(original::supportsFeature))
            .contains(LanguageFeature.LateinitVals)
    }
}

@OptIn(KaImplementationDetail::class, DirectDeclarationsAccess::class)
private fun KtFile.phases(): List<FirResolvePhase> =
    getOrBuildFirFile(resolutionFacade()).declarations.flatMap { it.withNested() }.map { it.resolvePhase }

@OptIn(DirectDeclarationsAccess::class)
private fun FirDeclaration.withNested(): List<FirDeclaration> =
    listOf(this) + (this as? FirRegularClass)?.declarations.orEmpty().flatMap { it.withNested() }
