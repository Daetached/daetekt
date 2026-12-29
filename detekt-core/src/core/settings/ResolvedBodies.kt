package dev.detekt.core.settings

import org.jetbrains.kotlin.analysis.api.KaImplementationDetail
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.projectStructure.KaModule
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.low.level.api.fir.api.LLResolutionFacade
import org.jetbrains.kotlin.analysis.low.level.api.fir.api.getOrBuildFirFile
import org.jetbrains.kotlin.analysis.low.level.api.fir.api.getResolutionFacade
import org.jetbrains.kotlin.fir.declarations.FirResolvePhase
import org.jetbrains.kotlin.fir.symbols.lazyResolveToPhaseRecursively
import org.jetbrains.kotlin.psi.KtFile

@OptIn(KaImplementationDetail::class)
internal fun KtFile.resolutionFacade(): LLResolutionFacade =
    analyze(this) { currentModule() }.getResolutionFacade(project)

@OptIn(KaImplementationDetail::class)
internal fun KtFile.resolveBodies() {
    getOrBuildFirFile(resolutionFacade()).lazyResolveToPhaseRecursively(FirResolvePhase.BODY_RESOLVE)
}

context(session: KaSession)
private fun currentModule(): KaModule = session.useSiteModule
