package dev.detekt.gradle

import dev.detekt.gradle.extensions.CompiledCode
import dev.detekt.gradle.extensions.DetektReportType
import dev.detekt.gradle.extensions.DetektReports
import dev.detekt.gradle.extensions.FailOnSeverity
import dev.detekt.gradle.internal.AnalyzedCode
import dev.detekt.gradle.internal.EngineVersions
import dev.detekt.gradle.internal.detektProcess
import dev.detekt.gradle.invoke.AllRulesArgument
import dev.detekt.gradle.invoke.AnalysisSessionsArgument
import dev.detekt.gradle.invoke.ApiVersionArgument
import dev.detekt.gradle.invoke.AutoCorrectArgument
import dev.detekt.gradle.invoke.BasePathArgument
import dev.detekt.gradle.invoke.BaselineArgumentOrEmpty
import dev.detekt.gradle.invoke.BuildUponDefaultConfigArgument
import dev.detekt.gradle.invoke.CacheArgument
import dev.detekt.gradle.invoke.ClasspathArgument
import dev.detekt.gradle.invoke.CliArgument
import dev.detekt.gradle.invoke.ConfigArgument
import dev.detekt.gradle.invoke.CustomReportArgument
import dev.detekt.gradle.invoke.DebugArgument
import dev.detekt.gradle.invoke.DefaultReportArgument
import dev.detekt.gradle.invoke.DetektInvoker
import dev.detekt.gradle.invoke.DetektWorkAction
import dev.detekt.gradle.invoke.DisableDefaultRuleSetArgument
import dev.detekt.gradle.invoke.ExplicitApiArgument
import dev.detekt.gradle.invoke.FailOnSeverityArgument
import dev.detekt.gradle.invoke.FreeArgs
import dev.detekt.gradle.invoke.FriendPathArgs
import dev.detekt.gradle.invoke.InputArgument
import dev.detekt.gradle.invoke.JdkHomeArgument
import dev.detekt.gradle.invoke.JvmTargetArgument
import dev.detekt.gradle.invoke.LanguageVersionArgument
import dev.detekt.gradle.invoke.MultiPlatformEnabledArgument
import dev.detekt.gradle.invoke.NoJdkArgument
import dev.detekt.gradle.invoke.OptInArguments
import dev.detekt.gradle.invoke.ParallelArgument
import dev.detekt.gradle.invoke.PluginPropertiesArgument
import dev.detekt.gradle.invoke.ProfileArgument
import dev.detekt.gradle.invoke.ValidateClasspathArgument
import dev.detekt.gradle.plugin.isWorkerApiEnabled
import org.gradle.api.Action
import org.gradle.api.Incubating
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.ProjectLayout
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.model.ReplacedBy
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Console
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SkipWhenEmpty
import org.gradle.api.tasks.SourceTask
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.gradle.workers.WorkerExecutor
import java.io.File
import javax.inject.Inject
import kotlin.io.path.Path

@CacheableTask
abstract class Detekt @Inject constructor(
    private val objects: ObjectFactory,
    private val workerExecutor: WorkerExecutor,
    private val providers: ProviderFactory,
) : SourceTask() {

    @get:Classpath
    abstract val detektClasspath: ConfigurableFileCollection

    @get:Classpath
    abstract val pluginClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val pluginProperties: MapProperty<String, String>

    @get:InputFiles // Why not InputFile? See https://github.com/gradle/gradle/issues/2016
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val baseline: RegularFileProperty

    @get:InputFiles
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val config: ConfigurableFileCollection

    @get:ReplacedBy("libraries")
    @get:Deprecated("Use 'libraries' instead.", ReplaceWith("libraries"))
    abstract val classpath: ConfigurableFileCollection

    @get:Classpath
    @get:Optional
    abstract val libraries: ConfigurableFileCollection

    @get:Internal
    abstract val friendPaths: ConfigurableFileCollection

    @get:Input
    @get:Optional
    abstract val apiVersion: Property<String>

    @get:Input
    @get:Optional
    abstract val languageVersion: Property<String>

    @get:Input
    @get:Optional
    abstract val jvmTarget: Property<String>

    @get:Internal
    abstract val jdkHome: DirectoryProperty

    @get:Console
    abstract val debug: Property<Boolean>

    @get:Internal
    abstract val parallel: Property<Boolean>

    @get:Internal
    abstract val analysisSessions: Property<Int>

    @get:Internal
    abstract val validateClasspath: Property<Boolean>

    @get:Internal
    abstract val trustCompilation: Property<Boolean>

    @get:Internal
    internal abstract val engineVersion: Property<String>

    @get:Nested
    abstract val compiledCode: CompiledCode

    @get:Input
    abstract val disableDefaultRuleSets: Property<Boolean>

    @get:Input
    abstract val buildUponDefaultConfig: Property<Boolean>

    @get:Input
    abstract val allRules: Property<Boolean>

    @get:Input
    abstract val optIn: ListProperty<String>

    @get:Input
    abstract val noJdk: Property<Boolean>

    @get:Input
    abstract val multiPlatformEnabled: Property<Boolean>

    @get:Input
    abstract val ignoreFailures: Property<Boolean>

    @get:Input
    @get:Optional
    abstract val failOnSeverity: Property<FailOnSeverity>

    @get:Input
    @get:Option(option = "auto-correct", description = "Allow rules to auto correct code if they support it")
    abstract val autoCorrect: Property<Boolean>

    @get:Inject
    internal abstract val projectLayout: ProjectLayout

    @get:Internal
    abstract val basePath: Property<String>

    @get:Input
    @get:Optional
    internal val basePathForCache: Provider<String> = basePath.map { path ->
        projectLayout.projectDirectory.asFile.toPath().relativize(Path(path)).toString()
    }

    /*
    Property must be open (as do the @Nested properties in DetektReports), see
    https://github.com/gradle/gradle/pull/12601 and https://github.com/gradle/gradle/issues/6619
     */
    @get:Nested
    open val reports: DetektReports = objects.newInstance(DetektReports::class.java)

    private val isDryRun = project.providers.gradleProperty(DRY_RUN_PROPERTY)

    @get:Input
    @get:Incubating
    abstract val freeCompilerArgs: ListProperty<String>

    @get:Input
    @get:Optional
    internal abstract val explicitApi: Property<String>

    private val profileProperty = project.providers.gradleProperty(PROFILE_PROPERTY)

    private val cacheProperty = project.providers.gradleProperty(CACHE_PROPERTY)

    init {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        val profile = profileProperty
        outputs.upToDateWhen { !profile.orNull.toBoolean() }
        outputs.doNotCacheIf("$PROFILE_PROPERTY is set") { profile.orNull.toBoolean() }
    }

    private val profileFile: File?
        get() = buildFileIf(profileProperty, "reports/detekt/profile/$name.md")

    @get:Internal
    internal val arguments
        get() = listOf(
            InputArgument(source),
            ClasspathArgument(libraries),
            ApiVersionArgument(apiVersion.orNull),
            LanguageVersionArgument(languageVersion.orNull),
            JvmTargetArgument(jvmTarget.orNull),
            JdkHomeArgument(jdkHome),
            ConfigArgument(config),
            BaselineArgumentOrEmpty(baseline.orNull),
            DefaultReportArgument(reports.checkstyle),
            DefaultReportArgument(reports.html),
            DefaultReportArgument(reports.sarif),
            DefaultReportArgument(reports.markdown),
            DebugArgument(debug.get()),
            ParallelArgument(parallel.get()),
            AnalysisSessionsArgument(analysisSessions.get()),
            ValidateClasspathArgument(validateClasspath.get() && !isAlreadyCompiled()),
            CacheArgument(buildFileIf(cacheProperty, "detekt-cache/$name.bin")),
            ProfileArgument(profileFile),
            BuildUponDefaultConfigArgument(buildUponDefaultConfig.get()),
            AllRulesArgument(allRules.get()),
            AutoCorrectArgument(autoCorrect.get()),
            FailOnSeverityArgument(
                ignoreFailures = ignoreFailures.get(),
                minSeverity = failOnSeverity.get()
            ),
            BasePathArgument(basePath.orNull),
            PluginPropertiesArgument(pluginProperties.get()),
            DisableDefaultRuleSetArgument(disableDefaultRuleSets.get()),
            FreeArgs(freeCompilerArgs.get()),
            OptInArguments(optIn.get()),
            FriendPathArgs(friendPaths),
            NoJdkArgument(noJdk.get()),
            ExplicitApiArgument(explicitApi.orNull),
            MultiPlatformEnabledArgument(multiPlatformEnabled.get()),
        ).plus(convertCustomReportsToArguments()).flatMap(CliArgument::toArgument)
            .plus("-no-stdlib")
            .plus("-no-reflect")

    private fun isAlreadyCompiled(): Boolean {
        if (!trustCompilation.get()) return false
        val analyzed = AnalyzedCode(
            sources = source.files,
            libraries = libraries.files,
            languageVersion = languageVersion.orNull,
            apiVersion = apiVersion.orNull,
            freeCompilerArgs = freeCompilerArgs.get(),
            engineKotlin = EngineVersions().kotlinOf(engineVersion.get()),
        )
        val difference = analyzed.differenceFrom(compiledCode)
        logger.info(
            if (difference == null) {
                "$name does not check for compiler errors, because an earlier step compiled the same code."
            } else {
                "$name checks for compiler errors, because $difference."
            }
        )
        return difference == null
    }

    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    override fun getSource(): FileTree = super.getSource()

    fun compiledCode(configure: Action<in CompiledCode>) {
        configure.execute(compiledCode)
    }

    fun reports(configure: Action<DetektReports>) {
        configure.execute(reports)
    }

    @TaskAction
    fun check() {
        if (debug.get()) printCliCommand()
        profileFile?.let(::writeJavaArguments)
        if (providers.isWorkerApiEnabled()) {
            logger.info("Executing $name using Worker API")
            val workQueue = workerExecutor.detektProcess()

            workQueue.submit(DetektWorkAction::class.java) { workParameters ->
                workParameters.arguments.set(arguments)
                workParameters.classpath.setFrom(detektClasspath, pluginClasspath)
                workParameters.ignoreFailures.set(ignoreFailures)
                workParameters.dryRun.set(isDryRun.orNull.toBoolean())
                workParameters.taskName.set(name)
            }
        } else {
            logger.info("Executing $name using DetektInvoker")
            DetektInvoker.create(isDryRun = isDryRun.orNull.toBoolean()).invokeCli(
                arguments = arguments,
                ignoreFailures = ignoreFailures.get(),
                classpath = detektClasspath.plus(pluginClasspath).files,
                taskName = name
            )
        }
    }

    private fun buildFileIf(property: Provider<String>, path: String): File? =
        if (property.orNull.toBoolean()) projectLayout.buildDirectory.file(path).get().asFile else null

    private fun writeJavaArguments(profile: File) {
        val java = listOf("-cp", (detektClasspath + pluginClasspath).asPath, "dev.detekt.cli.Main")
        val detekt = arguments - ProfileArgument(profile).toArgument().toSet()
        profile.parentFile.mkdirs()
        profile.resolveSibling("$name.args").writeText(
            (java + detekt).joinToString("\n") { argument ->
                val escaped = argument.replace(Regex("""[\\"]"""), """\\$0""")
                "\"$escaped\""
            }
        )
    }

    private fun printCliCommand() {
        val separatorLength = 80
        println(
            "==== To replicate this task in the cli, please invoke: "
                .let { it + "=".repeat(separatorLength - it.length) }
        )
        val arguments = buildList {
            if (!pluginClasspath.isEmpty) {
                add(pluginClasspath.joinToString(",", "--plugins "))
            }
            addAll(arguments)
        }
        println("java -jar detekt-cli-${engineVersion.get()}-all.jar ${arguments.joinToString(" ")}")
        println("=".repeat(separatorLength))
    }

    private fun convertCustomReportsToArguments(): List<CustomReportArgument> =
        reports.custom.map {
            val reportId = it.reportId
            val destination = it.outputLocation.asFile.orNull

            checkNotNull(reportId) { "If a custom report is specified, the reportId must be present" }
            check(!DetektReportType.isWellKnownReportId(reportId)) {
                "The custom report reportId may not be same as one of the default reports"
            }
            checkNotNull(destination) { "If a custom report is specified, the destination must be present" }
            check(!destination.isDirectory) {
                "If a custom report is specified, the destination must be not a directory"
            }

            CustomReportArgument(reportId, objects.fileProperty().getOrElse { destination })
        }
}

private const val DRY_RUN_PROPERTY = "detekt-dry-run"
private const val CACHE_PROPERTY = "detekt.cache"
private const val PROFILE_PROPERTY = "detekt.profile"
