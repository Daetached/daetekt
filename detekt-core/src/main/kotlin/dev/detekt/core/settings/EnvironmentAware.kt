package dev.detekt.core.settings

import com.intellij.mock.MockProject
import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileSystem
import com.intellij.openapi.vfs.impl.ZipHandler
import com.intellij.openapi.vfs.impl.jar.CoreJarFileSystem
import com.intellij.pom.PomModel
import com.intellij.pom.tree.TreeAspect
import dev.detekt.core.parser.createCompilerConfiguration
import dev.detekt.parser.DetektPomModel
import dev.detekt.tooling.api.spec.CompilerSpec
import dev.detekt.tooling.api.spec.LoggingSpec
import dev.detekt.tooling.api.spec.ProjectSpec
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaImplementationDetail
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.fir.utils.KaFirCacheCleaner
import org.jetbrains.kotlin.analysis.api.projectStructure.KaSourceModule
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.standalone.buildStandaloneAnalysisAPISession
import org.jetbrains.kotlin.analysis.project.structure.builder.KtLibraryModuleBuilder
import org.jetbrains.kotlin.analysis.project.structure.builder.buildKtLibraryModule
import org.jetbrains.kotlin.analysis.project.structure.builder.buildKtSdkModule
import org.jetbrains.kotlin.analysis.project.structure.builder.buildKtSourceModule
import org.jetbrains.kotlin.cli.common.CompilerSystemProperties
import org.jetbrains.kotlin.cli.common.config.kotlinSourceRoots
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreApplicationEnvironment
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.cli.jvm.compiler.jarfs.FastJarFileSystem
import org.jetbrains.kotlin.cli.jvm.config.jvmClasspathRoots
import org.jetbrains.kotlin.cli.jvm.modules.CoreJrtFileSystem
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.JvmTarget
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.config.friendPaths
import org.jetbrains.kotlin.config.jdkHome
import org.jetbrains.kotlin.config.jvmTarget
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.platform.jvm.JvmPlatforms
import org.jetbrains.kotlin.psi.KtFile
import java.io.File
import java.io.OutputStream
import java.io.PrintStream
import java.util.concurrent.atomic.AtomicBoolean

interface EnvironmentAware {
    val languageVersionSettings: LanguageVersionSettings
    val ktFiles: List<KtFile>
}

internal fun compilerConfiguration(
    projectSpec: ProjectSpec,
    compilerSpec: CompilerSpec,
    loggingSpec: LoggingSpec,
): CompilerConfiguration =
    createCompilerConfiguration(
        projectSpec.inputPaths.toList(),
        compilerSpec.classpath,
        compilerSpec.apiVersion,
        compilerSpec.languageVersion,
        compilerSpec.jvmTarget,
        compilerSpec.jdkHome,
        compilerSpec.freeCompilerArgs,
        if (loggingSpec.debug) loggingSpec.errorChannel.asPrintStream() else NullPrintStream,
    )

internal class EnvironmentFacade(
    private val configuration: CompilerConfiguration,
    contents: SourceContents = SourceContents(),
    stubs: SourceStubs? = null,
    onApplicationReady: () -> Unit = {},
    onFilesCreated: (List<KtFile>) -> Unit = {},
) : AutoCloseable,
    EnvironmentAware {

    private var sourceModule: KaSourceModule

    private val disposable: Disposable = Disposer.newDisposable()

    private val jars: FastJarFileSystem? = FastJarFileSystem.createIfUnmappingPossible()

    private val released = AtomicBoolean()

    @Volatile
    private var heldSession: Any? = null

    private var openProject: MockProject? = null

    override val languageVersionSettings: LanguageVersionSettings
        get() = configuration.languageVersionSettings

    @OptIn(KaExperimentalApi::class)
    override val ktFiles: List<KtFile>
        get() = sourceModule.psiRoots.filterIsInstance<KtFile>()

    init {
        ActiveEnvironments.acquire()
        try {
            val standaloneSession = buildStandaloneAnalysisAPISession(disposable) {
                ActiveEnvironments.keepApplication(configuration)
                NeverCanceled.install()
                onApplicationReady()
                // Required for autocorrect support
                registerProjectService(TreeAspect::class.java)
                registerProjectService(PomModel::class.java, DetektPomModel(project))

                buildKtModuleProvider {
                    val targetPlatform =
                        JvmPlatforms.jvmPlatformByTargetVersion(configuration.jvmTarget ?: JvmTarget.DEFAULT)
                    platform = targetPlatform
                    val localFileSystem: VirtualFileSystem = coreApplicationEnvironment.localFileSystem

                    val jdk = configuration.jdkHome?.let { jdkHome ->
                        buildKtSdkModule {
                            addBinaryRootsFromJdkHome(jdkHome.toPath(), isJre = false)
                            platform = targetPlatform
                            libraryName = "jdk"
                        }
                    }

                    val friends = configuration.friendPaths.takeIf { it.isNotEmpty() }
                        ?.let { paths ->
                            buildKtLibraryModule {
                                platform = targetPlatform
                                addRoots(paths.map(::File), localFileSystem, jars, contents)
                                libraryName = "friendDependencies"
                            }
                        }

                    val dependencies = buildKtLibraryModule {
                        platform = targetPlatform
                        addRoots(configuration.jvmClasspathRoots, localFileSystem, jars, contents)
                        libraryName = "regularDependencies"
                    }

                    val sourceFiles: List<VirtualFile> = configuration.kotlinSourceRoots.map { root ->
                        SourceVirtualFile(File(root.path), localFileSystem, contents)
                    }

                    sourceModule = buildKtSourceModule {
                        addSourceVirtualFiles(sourceFiles)
                        platform = targetPlatform
                        moduleName = "source"

                        jdk?.let { addRegularDependency(it) }
                        friends?.let {
                            // Friend dependencies must also be declared as regular dependencies - https://github.com/JetBrains/kotlin/commit/69cfa0498a76f0c3eec39eb06b5de70a0d06e41a
                            addFriendDependency(it)
                            addRegularDependency(it)
                        }
                        addRegularDependency(dependencies)

                        languageVersionSettings = KnownFeatures(configuration.languageVersionSettings)
                    }
                    stubs?.install(ktFiles)
                    onFilesCreated(ktFiles)

                    addModule(sourceModule)
                }
            }
            openProject = standaloneSession.project as? MockProject
            openProject?.removeCacheCleaner()
        } catch (@Suppress("TooGenericExceptionCaught") error: Throwable) {
            dispose()
            throw error
        }
    }

    fun holdSession() {
        heldSession = analyze(sourceModule) { currentSession() }
    }

    fun shareBetweenThreads(): Boolean = openProject?.let(SharedSession::guard) == true

    fun dispose() {
        heldSession = null
        openProject = null
        Disposer.dispose(disposable)
        jars?.clearHandlersCache()
        if (released.compareAndSet(false, true)) ActiveEnvironments.release()
    }

    override fun close() {
        dispose()
    }
}

context(session: KaSession)
internal fun currentSession(): Any = session

@OptIn(KaImplementationDetail::class)
private fun MockProject.removeCacheCleaner() {
    picoContainer.unregisterComponent(KaFirCacheCleaner::class.java.name)
}

/** Counts the open environments and keeps the application they share, whose index of Kotlin's built-ins never changes. */
@OptIn(CoreEnvironmentDeprecation::class)
private object ActiveEnvironments {
    private val application: Disposable = Disposer.newDisposable("detekt application")

    private var kept: KotlinCoreApplicationEnvironment? = null

    private var active = 0

    init {
        val keepalive = CompilerSystemProperties.KOTLIN_COMPILER_ENVIRONMENT_KEEPALIVE_PROPERTY.property
        CompilerSystemProperties.systemPropertyGetter = { name ->
            if (name == keepalive) null else System.getProperty(name)
        }
    }

    @Synchronized
    fun acquire() {
        active++
    }

    @Synchronized
    fun keepApplication(configuration: CompilerConfiguration) {
        val current = KotlinCoreEnvironment.applicationEnvironment
        if (kept !== current) {
            kept = KotlinCoreEnvironment.getOrCreateApplicationEnvironment(application, configuration)
        }
    }

    @Synchronized
    fun release() {
        active--
        if (active == 0) clearJarCaches()
    }
}

private fun KtLibraryModuleBuilder.addRoots(
    roots: List<File>,
    fileSystem: VirtualFileSystem,
    jars: FastJarFileSystem?,
    contents: SourceContents,
) {
    val (directories, archives) = roots.partition(contents::isDirectory)
    addBinaryVirtualFiles(directories.map { contents.classDirectory(it, fileSystem) })
    val (mapped, others) = archives.partition { jars != null && it.extension == "jar" && it.exists() }
    addBinaryVirtualFiles(mapped.mapNotNull { jars?.findFileByPath("${it.path}!/") })
    addBinaryRoots(others.map { it.toPath() })
}

@OptIn(CoreEnvironmentDeprecation::class)
private fun clearJarCaches() {
    ZipHandler.clearFileAccessorCache()
    val applicationEnvironment = KotlinCoreEnvironment.applicationEnvironment ?: return
    (applicationEnvironment.jarFileSystem as? CoreJarFileSystem)?.clearHandlersCache()
    (applicationEnvironment.jrtFileSystem as? CoreJrtFileSystem)?.clearRoots()
}

private object NullPrintStream : PrintStream(
    object : OutputStream() {
        override fun write(b: Int) {
            // no-op
        }
    }
)

private fun Appendable.asPrintStream(): PrintStream {
    val appendable = this
    return if (appendable is PrintStream) {
        appendable
    } else {
        PrintStream(
            object : OutputStream() {
                override fun write(b: Int) {
                    appendable.append(b.toChar())
                }
            }
        )
    }
}
