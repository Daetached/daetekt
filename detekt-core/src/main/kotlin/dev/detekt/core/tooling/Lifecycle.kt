package dev.detekt.core.tooling

import dev.detekt.api.Config
import dev.detekt.api.Detektion
import dev.detekt.api.FileProcessListener
import dev.detekt.api.Issue
import dev.detekt.api.RuleSetProvider
import dev.detekt.core.Analyzer
import dev.detekt.core.CompilerErrors
import dev.detekt.core.FileProcessorLocator
import dev.detekt.core.ProcessingSettings
import dev.detekt.core.RuleDescriptor
import dev.detekt.core.SessionPlan
import dev.detekt.core.cache.ResultCache
import dev.detekt.core.config.validation.checkConfiguration
import dev.detekt.core.extensions.handleReportingExtensions
import dev.detekt.core.getRules
import dev.detekt.core.planSessions
import dev.detekt.core.rules.createRuleProviders
import dev.detekt.core.settings.FinishedFiles
import dev.detekt.core.settings.SharedSession
import dev.detekt.core.util.PerformanceMonitor.Phase
import dev.detekt.core.util.Profiler
import dev.detekt.core.util.ProgressFile
import dev.detekt.tooling.api.AnalysisMode
import org.jetbrains.kotlin.psi.KtFile
import java.lang.management.ManagementFactory
import java.util.zip.CRC32

internal class Lifecycle(
    val baselineConfig: Config,
    val settings: ProcessingSettings,
    val processorsProvider: () -> List<FileProcessListener> = { FileProcessorLocator(settings).load() },
    val ruleSetsProvider: () -> List<RuleSetProvider> = { settings.createRuleProviders() },
) {

    private val profiler: Profiler = settings.monitor.profiler

    private val progress: ProgressFile = settings.monitor.progress

    private val analysisMode: AnalysisMode = settings.spec.projectSpec.analysisMode

    private val isFullAndReadOnly: Boolean =
        analysisMode == AnalysisMode.Full && !settings.spec.rulesSpec.autoCorrect

    private fun <R> measure(phase: Phase, block: () -> R): R = settings.monitor.measure(phase, block)

    fun analyze(): Detektion {
        measure(Phase.ValidateConfig) { checkConfiguration(settings, baselineConfig) }
        val files = settings.ktFiles
        val cache = openCache(files)
        val everythingReused = cache != null && files.all(cache::reuses)
        val plan = measure(Phase.Parsing) { if (everythingReused) null else prepareSessions(files) }
        val (processors, rules) = measure(Phase.LoadingExtensions) {
            val rules = getRules(
                analysisMode = analysisMode,
                ruleSetProviders = ruleSetsProvider.invoke(),
                config = settings.config,
                log = settings::debug,
            )
            processorsProvider.invoke() to rules
        }

        val result = measure(Phase.Analyzer) {
            processors.forEach { it.onStart(files) }
            val issues = findIssues(files, plan, rules, processors, cache)
            val detektion = Detektion(issues, rules.map { it.ruleInstance })
            processors.fold(detektion) { acc, processor -> processor.onFinish(files, acc) }
        }

        if (cache != null && !everythingReused) {
            progress.phase("SaveCache")
            profiler.stage("SaveCache") { cache.save() }
        }
        if (profiler.enabled) {
            val threads = plan?.sessions?.size ?: 1
            profiler.headline("${files.size} files on $threads threads, ${fingerprint(result.issues)}")
            progress.phase("DumpHeap")
            profiler.dumpHeap()
        }
        return measure(Phase.Reporting) { handleReportingExtensions(settings, result) }
    }

    private fun findIssues(
        files: List<KtFile>,
        plan: SessionPlan?,
        rules: List<RuleDescriptor>,
        processors: List<FileProcessListener>,
        cache: ResultCache?,
    ): List<Issue> {
        val errors = CompilerErrors(settings, cache).takeIf { checksCompilerErrors() }
        val finishedFiles = if (isFullAndReadOnly) FinishedFiles(files.size, settings::info) else null
        val active = rules.filter { it.ruleInstance.active }
        val analyzer = Analyzer(settings, active, processors, analysisMode, cache, errors, finishedFiles)
        val issues = warnOnHeapPressure {
            if (plan == null) analyzer.run(files) else analyzer.runMultiSession(files, plan)
        }
        errors?.report(files)
        return issues
    }

    private fun checksCompilerErrors(): Boolean {
        if (analysisMode != AnalysisMode.Full) return false
        val isRequested = settings.spec.executionSpec.validateClasspath
        if (!isRequested) {
            settings.debug { "Classpath validation is off. Compiler errors in the sources are not reported." }
        }
        return isRequested
    }

    private fun openCache(files: List<KtFile>): ResultCache? {
        if (settings.spec.executionSpec.cacheFile == null) return null
        progress.phase("OpenCache")
        return profiler.stage("OpenCache") { ResultCache.open(settings, files) }
    }

    private fun prepareSessions(files: List<KtFile>): SessionPlan? {
        val plan = sessionPlan(files)
        if (isFullAndReadOnly) settings.holdAnalysisSessions()
        return plan
    }

    private fun sessionPlan(files: List<KtFile>): SessionPlan? {
        val requested = settings.spec.executionSpec.analysisSessions
        if (requested <= 1) return null
        val count = if (isFullAndReadOnly) minOf(requested, files.size) else 1
        if (count <= 1) {
            settings.debug { "Analysis sessions requested: $requested. Running on a single session." }
            return null
        }
        if (SharedSession.isAllowed) {
            if (settings.shareAnalysisSession()) {
                settings.debug { "Running full analysis on $count threads that share one session." }
                return planSessions(files, List(count) { files })
            }
            settings.info("The analysis session cannot be shared between threads. Every thread loads its own.")
        }
        settings.debug { "Running full analysis on $count sessions." }
        return planSessions(files, settings.openAnalysisSessions(count).map { it.ktFiles })
    }

    private fun <R> warnOnHeapPressure(block: () -> R): R {
        val startNanos = System.nanoTime()
        val startGcMillis = gcMillis()
        val result = block()
        val wallMillis = (System.nanoTime() - startNanos) / NANOS_PER_MILLI
        val gcShare = if (wallMillis > 0) (gcMillis() - startGcMillis) * PERCENT / wallMillis else 0
        if (wallMillis >= MIN_WALL_MILLIS && gcShare >= GC_SHARE_LIMIT) {
            val heap = Runtime.getRuntime().maxMemory() / BYTES_PER_MEGABYTE
            settings.info(
                "Garbage collection took $gcShare% of the analysis. The JVM heap of $heap MB is too small. " +
                    "Raise the heap or lower the number of analysis sessions."
            )
        }
        return result
    }

    private fun gcMillis(): Long =
        ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime.coerceAtLeast(0L) }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
        const val PERCENT = 100L
        const val MIN_WALL_MILLIS = 5_000L
        const val GC_SHARE_LIMIT = 30L
        const val BYTES_PER_MEGABYTE = 1024L * 1024L
    }
}

private fun fingerprint(issues: List<Issue>): String {
    val checksum = CRC32()
    issues.map { issue ->
        val rule = issue.ruleInstance
        "${rule.ruleSetId}:${rule.id} ${issue.location.path}:${issue.location.source} ${issue.message}"
    }
        .sorted()
        .forEach { checksum.update(it.toByteArray()) }
    return "${issues.size} issues before the baseline, checksum ${checksum.value.toString(HEXADECIMAL)}"
}

private const val HEXADECIMAL = 16
