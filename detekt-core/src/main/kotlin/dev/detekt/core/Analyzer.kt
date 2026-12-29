package dev.detekt.core

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.FileProcessListener
import dev.detekt.api.Finding
import dev.detekt.api.Issue
import dev.detekt.api.Location
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.RuleInstance
import dev.detekt.api.Severity
import dev.detekt.api.internal.ReadsOtherFiles
import dev.detekt.api.internal.RequiresSuppressionInfo
import dev.detekt.api.internal.SubtreeIndex
import dev.detekt.api.internal.whichDetekt
import dev.detekt.api.valueOrDefault
import dev.detekt.core.cache.ResultCache
import dev.detekt.core.cache.cacheKey
import dev.detekt.core.settings.FinishedFiles
import dev.detekt.core.settings.TreeReferences
import dev.detekt.core.settings.resolveBodies
import dev.detekt.core.suppressors.SuppressionUsage
import dev.detekt.core.suppressors.findSuppression
import dev.detekt.core.suppressors.isSuppressedBy
import dev.detekt.core.util.PathFilterPool
import dev.detekt.core.util.Profiler
import dev.detekt.core.util.ProgressFile
import dev.detekt.core.util.pathRelativeTo
import dev.detekt.detekt_core.BuildConfig
import dev.detekt.suppressors.buildSuppressors
import dev.detekt.tooling.api.AnalysisMode
import dev.detekt.utils.PathFilters
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Path

@Suppress("LongParameterList")
internal class Analyzer(
    private val settings: ProcessingSettings,
    rules: List<RuleDescriptor>,
    private val processors: List<FileProcessListener>,
    private val analysisMode: AnalysisMode,
    private val cache: ResultCache? = null,
    private val compilerErrors: CompilerErrors? = null,
    private val finishedFiles: FinishedFiles? = null,
) {
    private val profiler: Profiler = settings.monitor.profiler
    private val progress: ProgressFile = settings.monitor.progress
    private val basePath: Path = settings.spec.projectSpec.basePath
    private val treeReferences = TreeReferences()
    private val filteredRules: List<FilteredRule> = withFilters(rules)
    private val instances: Map<String, RuleInstance> =
        rules.map { it.ruleInstance }.associateBy { it.cacheKey }
    private val uncachedRules: List<FilteredRule> =
        if (cache == null) {
            emptyList()
        } else {
            filteredRules.filter { it.descriptor.ruleProvider(it.descriptor.config) is ReadsOtherFiles }
        }
    private val needsBodies: Boolean =
        analysisMode == AnalysisMode.Full &&
            (compilerErrors != null || rules.any { it.ruleProvider(it.config) is RequiresAnalysisApi })

    fun run(ktFiles: Collection<KtFile>): List<Issue> {
        val languageVersionSettings = settings.languageVersionSettings
        progress.files(ktFiles.size)

        return if (settings.spec.executionSpec.parallelAnalysis && analysisMode != AnalysisMode.Full) {
            runAsync(ktFiles, languageVersionSettings)
        } else {
            runSync(ktFiles, languageVersionSettings)
        }
    }

    fun runMultiSession(primaryFiles: Collection<KtFile>, plan: SessionPlan): List<Issue> {
        val languageVersionSettings = settings.languageVersionSettings
        progress.files(primaryFiles.size)
        val results = runOnSessions(plan, profiler) { file ->
            runCatching { checkAndAnalyze(file, languageVersionSettings) }
                .getOrElse { throwIllegalStateException(file, it) }
                .also { progress.fileDone(file.name) }
        }
        return primaryFiles.flatMap { file ->
            processors.forEach { it.onProcess(file) }
            val issues = results[file.absolutePath()].orEmpty()
            processors.forEach { it.onProcessComplete(file, issues) }
            issues
        }
    }

    private fun runSync(ktFiles: Collection<KtFile>, languageVersionSettings: LanguageVersionSettings): List<Issue> =
        profiler.worker {
            ktFiles.flatMap { file ->
                processors.forEach { it.onProcess(file) }
                val issues = runCatching { checkAndAnalyze(file, languageVersionSettings) }
                    .getOrElse { throwIllegalStateException(file, it) }
                processors.forEach { it.onProcessComplete(file, issues) }
                progress.fileDone(file.name)
                issues
            }
        }

    private fun runAsync(ktFiles: Collection<KtFile>, languageVersionSettings: LanguageVersionSettings): List<Issue> {
        val service = settings.taskPool
        val tasks: TaskList<List<Issue>?> = ktFiles.map { file ->
            service.task {
                processors.forEach { it.onProcess(file) }
                val issues = analyze(file, languageVersionSettings)
                processors.forEach { it.onProcessComplete(file, issues) }
                progress.fileDone(file.name)
                issues
            }.recover { throwIllegalStateException(file, it) }
        }
        return awaitAll(tasks).filterNotNull().flatten()
    }

    private fun checkAndAnalyze(file: KtFile, languageVersionSettings: LanguageVersionSettings): List<Issue> {
        val isReused = cache?.reuses(file) == true
        val work = {
            if (needsBodies && !isReused) resolveBodies(file)
            compilerErrors?.check(file)
            analyze(file, languageVersionSettings)
        }
        return if (finishedFiles == null) work() else finishedFiles.analyzing(file, hasBodies = !isReused, work)
    }

    private fun resolveBodies(file: KtFile) {
        try {
            file.resolveBodies()
        } catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
            settings.debug { "${file.name} could not be resolved as a whole, only piece by piece. $error" }
        }
    }

    private fun analyze(file: KtFile, languageVersionSettings: LanguageVersionSettings): List<Issue> {
        val stored = cache?.issuesOf(file, instances)
        return when {
            stored == null || (uncachedRules.isNotEmpty() && "Suppress" in file.text) -> {
                val issues = visit(file, filteredRules, languageVersionSettings)
                val uncached = uncachedRules.map { it.descriptor.ruleInstance }
                cache?.record(file, issues.filterNot { it.ruleInstance in uncached })
                issues
            }

            uncachedRules.isEmpty() -> stored

            else -> {
                val order = instances.keys.withIndex().associate { (index, key) -> key to index }
                (stored + visit(file, uncachedRules, languageVersionSettings))
                    .sortedBy { order[it.ruleInstance.cacheKey] }
            }
        }
    }

    private fun visit(
        file: KtFile,
        rules: List<FilteredRule>,
        languageVersionSettings: LanguageVersionSettings,
    ): List<Issue> {
        if (analysisMode == AnalysisMode.Full) treeReferences.bind(file)
        val relativePath by lazy(LazyThreadSafetyMode.NONE) { file.pathRelativeTo(basePath) }
        val ignored = HashMap<PathFilters, Boolean>()
        val canSuppress = file.annotationEntries.isNotEmpty()
        val (suppressionRules, otherRules) = rules.asSequence()
            .filter { rule -> rule.filters.none { ignored.getOrPut(it) { it.isIgnored(relativePath) } } }
            .filterNot { filtered ->
                val ruleInstance = filtered.descriptor.ruleInstance
                canSuppress && file.isSuppressedBy(ruleInstance.id, filtered.aliases, ruleInstance.ruleSetId)
            }
            .map { it to it.descriptor.ruleProvider(it.descriptor.config) }
            .partition { (_, rule) -> rule is RequiresSuppressionInfo }
        val (correctableRules, regularRules) = otherRules.partition { (_, rule) -> rule.autoCorrect }
        val usage = if (suppressionRules.isEmpty()) null else SuppressionUsage(file)
        val ordered = correctableRules + regularRules + suppressionRules

        return if (correctableRules.isEmpty()) {
            SubtreeIndex.use(file) { runRules(file, ordered, usage, languageVersionSettings) }
        } else {
            runRules(file, ordered, usage, languageVersionSettings)
        }
    }

    private fun runRules(
        file: KtFile,
        rules: List<Pair<FilteredRule, Rule>>,
        usage: SuppressionUsage?,
        languageVersionSettings: LanguageVersionSettings,
    ): List<Issue> =
        rules.flatMap { (filtered, rule) ->
            val ruleInstance = filtered.descriptor.ruleInstance
            if (rule is RequiresSuppressionInfo && usage != null) {
                rule.isUnusedSuppression = usage::isUnused
            }
            val findings = profiler.rule(ruleInstance.cacheKey) { rule.visitFile(file, languageVersionSettings) }
            if (rule !is RequiresSuppressionInfo) usage?.recordRule(ruleInstance, findings)
            if (findings.isEmpty()) return@flatMap emptyList<Issue>()
            findings
                .filterNot { finding ->
                    val element = finding.entity.ktElement
                    val match = element.findSuppression(ruleInstance.id, filtered.aliases, ruleInstance.ruleSetId)
                    if (match != null) usage?.recordSuppression(match)
                    match != null
                }
                .filterSuppressedFindings(rule, analysisMode, file)
                .map { it.toIssue(ruleInstance, ruleInstance.severity, basePath) }
        }

    private fun withFilters(rules: List<RuleDescriptor>): List<FilteredRule> {
        val pool = PathFilterPool()
        return rules.map { descriptor ->
            FilteredRule(descriptor, listOfNotNull(descriptor.config.parent, descriptor.config).mapNotNull(pool::of))
        }
    }

    private class FilteredRule(val descriptor: RuleDescriptor, val filters: List<PathFilters>) {
        val aliases: Set<String> by lazy {
            descriptor.config.valueOrDefault(Config.ALIASES_KEY, emptyList<String>()).toSet()
        }
    }
}

private fun List<Finding>.filterSuppressedFindings(
    rule: Rule,
    analysisMode: AnalysisMode,
    file: KtFile,
): List<Finding> {
    val suppressors = buildSuppressors(rule, analysisMode)
    if (suppressors.isEmpty()) return this
    // Some rules (e.g. the ktlint wrapper) report findings on a copy of the file. That copy is not part of the
    // analysis session, so its elements can't be resolved and only the suppressors of the light mode are safe.
    val lightSuppressors by lazy(LazyThreadSafetyMode.NONE) { buildSuppressors(rule, AnalysisMode.Light) }
    return filter { finding ->
        val applicableSuppressors =
            if (finding.entity.ktElement.containingKtFile == file) suppressors else lightSuppressors
        applicableSuppressors.none { suppressor -> suppressor.shouldSuppress(finding) }
    }
}

private fun throwIllegalStateException(file: KtFile, error: Throwable): Nothing {
    val message = """
        Analyzing ${file.absolutePath()} led to an exception.
        Location: ${error.stackTrace.firstOrNull()?.toString()}
        The original exception type was: ${error.javaClass.name}
        The original exception message was: ${error.localizedMessage}
        Running detekt '${whichDetekt()}' for Kotlin '${BuildConfig.KOTLIN_VERSION}' on Java '${whichJava()}' on OS '${whichOS()}'
        If the exception message does not help, please feel free to create an issue on our GitHub page.
    """.trimIndent()
    throw IllegalStateException(message, error)
}

private fun Finding.toIssue(rule: RuleInstance, severity: Severity, basePath: Path): Issue =
    Issue(
        ruleInstance = rule,
        entity = entity.toIssue(basePath),
        references = references.map { it.toIssue(basePath) },
        message = message,
        severity = severity,
        suppressReasons = suppressReasons,
    )

private fun Entity.toIssue(basePath: Path): Issue.Entity = Issue.Entity(signature, location.toIssue(basePath))

private fun Location.toIssue(basePath: Path): Issue.Location =
    Issue.Location(source, endSource, text, basePath.relativize(path))
