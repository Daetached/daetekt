@file:OptIn(KaExperimentalApi::class)

package dev.detekt.core.settings

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Issue
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.core.ResolvedCallRule
import dev.detekt.core.runMultiSessionAnalysis
import dev.detekt.core.writeRuleConfig
import dev.detekt.core.writeSharedCallFixture
import dev.detekt.test.utils.StringPrintStream
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.resolution.function
import org.jetbrains.kotlin.analysis.api.resolution.single
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.resolution.tryResolveCall
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.findDescendantOfType
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference

class FinishedFilesSpec {

    @ParameterizedTest
    @ValueSource(ints = [1, 4])
    fun `calls still resolve in every file, also in one that was released before`(threads: Int, @TempDir dir: Path) {
        writeSharedCallFixture(dir, FILE_COUNT)
        writeRuleConfig(dir, "ResolvedCallRule", "FirstFileRule")
        val first = AtomicReference<KtFile>()
        val rules: List<(Config) -> Rule> = listOf(::ResolvedCallRule, { config -> FirstFileRule(config, first) })
        val console = StringPrintStream()

        val result = runMultiSessionAnalysis(dir, threads, rules, output = console)

        assertThat(result.error).isNull()
        assertThat(result.container?.issues.orEmpty().map(Issue::message))
            .hasSize(2 * FILE_COUNT)
            .containsOnly("resolved=fixture.Shared.value", "first=fixture.Shared.value")
        assertThat(console.toString()).doesNotContain("stay in memory")
    }

    private companion object {
        const val FILE_COUNT = 90
    }
}

private class FirstFileRule(config: Config, private val first: AtomicReference<KtFile>) :
    Rule(config, "Resolves the call of the first visited file again for every file."),
    RequiresAnalysisApi {

    override fun visitKtFile(file: KtFile) {
        val own = file.findDescendantOfType<KtCallExpression>() ?: return
        first.compareAndSet(null, file)
        val call = checkNotNull(first.get().findDescendantOfType<KtCallExpression>())
        val callee = analyze(call) {
            call.tryResolveCall()?.single?.function?.symbol?.callableId?.asSingleFqName()?.asString()
        }
        report(Finding(Entity.from(own), "first=$callee"))
    }
}
