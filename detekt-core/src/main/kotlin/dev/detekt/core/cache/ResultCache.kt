package dev.detekt.core.cache

import dev.detekt.api.Issue
import dev.detekt.api.RuleInstance
import dev.detekt.core.ProcessingSettings
import dev.detekt.core.absolutePath
import org.jetbrains.kotlin.psi.KtFile
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.invariantSeparatorsPathString

internal class ResultCache private constructor(
    private val path: Path,
    private val settings: ProcessingSettings,
    private val files: List<KtFile>,
) {
    private val fingerprint: String
    private val states: Map<String, FileState>
    private val earlier: CacheContent?
    private val classDirectories: List<File> =
        settings.spec.compilerSpec.classpath.map { it.toFile() }.filter { it.isDirectory }

    private val contents: Map<String, String> =
        files.associate { keyOf(it) to digestOf(it.viewProvider.contents.toString()) }

    private val changedFacts = HashMap<String, SourceFacts>()
    private var classes: Map<String, ClassEntry>? = null
    private val reusable: Set<String>
    private val fresh = ConcurrentHashMap<String, List<StoredIssue>>()
    private val broken: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init {
        val stored = CacheStore.read(path)
        val inputs = InputFingerprint(stored?.states.orEmpty())
        fingerprint = inputs.of(settings)
        states = inputs.states
        earlier = stored?.takeIf { it.fingerprint == fingerprint }
        reusable = earlier?.let(::findReusable).orEmpty()
        settings.monitor.profiler.headline("${reusable.size} of ${files.size} files reused from the cache")
        settings.debug { "Results of ${reusable.size} of ${files.size} files are taken from $path." }
    }

    fun reuses(file: KtFile): Boolean = keyOf(file) in reusable

    fun issuesOf(file: KtFile, rules: Map<String, RuleInstance>): List<Issue>? {
        val key = keyOf(file)
        val stored = earlier?.files?.get(key)?.issues?.takeIf { key in reusable } ?: return null
        return stored.map { it.toIssue(rules.getValue(it.rule)) }
    }

    fun record(file: KtFile, issues: List<Issue>) {
        fresh[keyOf(file)] = issues.map { it.toStored() }
    }

    fun recordCompilerError(file: KtFile) {
        broken += keyOf(file)
    }

    fun save() {
        val saved = ConcurrentHashMap<String, CachedFile>()
        files.parallelStream().forEach { file ->
            val key = keyOf(file)
            saved[key] = earlier?.files?.get(key)?.takeIf { key in reusable }
                ?: CachedFile(
                    content = contents.getValue(key),
                    sourceKey = sourceKeyOf(file),
                    facts = factsOf(key, file),
                    issues = fresh[key].takeIf { key !in broken },
                )
        }
        val scanned = classes ?: scan(saved.values.mapTo(HashSet()) { it.sourceKey })
        try {
            CacheStore.write(path, CacheContent(fingerprint, states, scanned, saved))
        } catch (error: IOException) {
            settings.info("The result cache $path could not be written: $error")
        }
    }

    private fun findReusable(stored: CacheContent): Set<String> {
        val byKey = files.associateBy(::keyOf)
        val same = byKey.keys.filterTo(HashSet()) { stored.files[it]?.content == contents[it] }
        byKey.filterKeys { it !in same }.forEach { (key, file) -> changedFacts[key] = sourceFactsOf(file) }
        val sources = byKey.mapTo(HashSet()) { (key, file) ->
            if (key in same) stored.files.getValue(key).sourceKey else sourceKeyOf(file)
        }
        val scanned = scan(sources)
        classes = scanned

        val before = stored.files.mapValues { it.value.facts.declared } + declaredBy(stored.classes)
        val after = byKey.mapValues { (key, _) -> stored.factsOf(key, same).declared } + declaredBy(scanned)
        val changedNames = NameChanges(before, after).names()
        if (changedNames.any(::isUsedWithoutMention)) return emptySet()
        return same.filterTo(HashSet()) { key ->
            val file = stored.files.getValue(key)
            file.issues != null && file.facts.words.none { it in changedNames }
        }
    }

    private fun CacheContent.factsOf(key: String, same: Set<String>): SourceFacts =
        if (key in same) files.getValue(key).facts else changedFacts.getValue(key)

    private fun factsOf(key: String, file: KtFile): SourceFacts {
        val same = earlier?.files?.get(key)?.takeIf { it.content == contents[key] }
        return changedFacts[key] ?: same?.facts ?: sourceFactsOf(file)
    }

    private fun scan(sources: Set<String>): Map<String, ClassEntry> =
        scanClasses(classDirectories, earlier?.classes.orEmpty(), sources)

    private fun declaredBy(entries: Map<String, ClassEntry>): Map<String, Declared> =
        entries.entries.associate { (key, entry) -> "class:$key" to entry.declared }

    private fun keyOf(file: KtFile): String =
        settings.basePath.relativize(file.absolutePath()).invariantSeparatorsPathString

    companion object {
        fun open(settings: ProcessingSettings, files: List<KtFile>): ResultCache? {
            val path = settings.spec.executionSpec.cacheFile ?: return null
            if (settings.spec.rulesSpec.autoCorrect) return null
            return ResultCache(path, settings, files)
        }
    }
}

internal val RuleInstance.cacheKey: String
    get() = "${ruleSetId.value}:$id"

private fun Issue.toStored(): StoredIssue =
    StoredIssue(ruleInstance.cacheKey, severity, message, suppressReasons, listOf(entity) + references)

private fun StoredIssue.toIssue(rule: RuleInstance): Issue =
    Issue(rule, entities.first(), entities.drop(1), message, severity, suppressReasons)
