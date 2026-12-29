import com.gradle.develocity.agent.gradle.test.DevelocityTestConfiguration
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar
import org.gradle.api.tasks.SourceSet.MAIN_SOURCE_SET_NAME
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("packaging")
    kotlin("jvm")
    id("jacoco")
}

val isGradlePlugin = moduleName == "detekt-gradle-plugin"
val versionCatalog = versionCatalogs.named("libs")
val jvmMajorVersion = versionCatalog.findVersion("jvmTarget").get().requiredVersion.toInt()

jacoco.toolVersion = versionCatalog.findVersion("jacoco").get().requiredVersion

@Suppress("MagicNumber")
val largeSuiteForks = mapOf(
    "detekt-rules" to 8,
)

@Suppress("MagicNumber")
val parallelTestTasks: Int = (Runtime.getRuntime().availableProcessors() / 6).coerceAtLeast(1)

val testSlots = gradle.sharedServices.registerIfAbsent("testSlots", TestSlots::class.java) {
    maxParallelUsages = parallelTestTasks
}

if (!isGradlePlugin) {
    fun sourcesOf(sourceSet: String) = if (sourceSet == MAIN_SOURCE_SET_NAME) "src" else sourceSet
    fun resourcesOf(sourceSet: String) = if (sourceSet == MAIN_SOURCE_SET_NAME) "resources" else "${sourceSet}Resources"
    sourceSets.configureEach {
        java.setSrcDirs(listOf(sourcesOf(name)))
        resources.setSrcDirs(listOf(resourcesOf(name)))
    }
    kotlin.sourceSets.configureEach {
        kotlin.setSrcDirs(listOf(sourcesOf(name)))
    }
}

tasks.withType<JavaExec>().configureEach {
    jvmArgumentProviders.add(UnsafeMemoryAccess(javaLauncher))
}

tasks.withType<Test>().configureEach {
    if (project.moduleName !in largeSuiteForks) usesService(testSlots)
    @Suppress("MagicNumber")
    val functionalForks = if (name.startsWith("functionalTest")) 4 else 1
    maxParallelForks = largeSuiteForks[project.moduleName] ?: functionalForks
    systemProperty("kotlin.environment.keepalive", "true")
    systemProperty("junit.jupiter.testinstance.lifecycle.default", "per_class")
    systemProperty("junit.platform.discovery.issue.severity.critical", "INFO")
    val compileTestSnippets = providers.gradleProperty("compile-test-snippets").orNull.toBoolean()
    systemProperty("compile-test-snippets", compileTestSnippets)

    maxHeapSize = "3g"
    jvmArgs("-XX:+UseSerialGC")

    jvmArgumentProviders.add(UnsafeMemoryAccess(javaLauncher))

    testLogging {
        // set options for log level LIFECYCLE
        events = setOf(
            TestLogEvent.FAILED,
            TestLogEvent.STANDARD_ERROR,
            TestLogEvent.STANDARD_OUT,
            TestLogEvent.SKIPPED
        )
        exceptionFormat = TestExceptionFormat.FULL
        showExceptions = true
        showCauses = true
        showStackTraces = true
    }

    configure<JacocoTaskExtension> {
        isEnabled = providers.environmentVariable("CI").isPresent || providers.gradleProperty("coverage").isPresent
        includes = listOf("dev.detekt.*")
    }

    configure<DevelocityTestConfiguration> {
        testRetry {
            @Suppress("MagicNumber")
            if (providers.environmentVariable("CI").isPresent) {
                maxRetries = 3
                maxFailures = 20
            }
        }
        predictiveTestSelection {
            enabled = providers.gradleProperty("enablePTS").map(String::toBooleanStrict)
        }
    }
}

kotlin {
    jvmToolchain(versionCatalog.findVersion("jdk").get().requiredVersion.toInt())
    coreLibrariesVersion = versionCatalog.findVersion("kotlin-analysisApi").get().requiredVersion

    compilerOptions {
        jvmTarget = JvmTarget.fromTarget(jvmMajorVersion.toString())

        extraWarnings = true
        allWarningsAsErrors = providers.gradleProperty("warningsAsErrors").orNull.toBoolean()
        freeCompilerArgs.add(jvmTarget.map { "-Xjdk-release=${it.target}" })

        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
        freeCompilerArgs.add("-Xreturn-value-checker=check")

        if (!isGradlePlugin) {
            // Only enable progressive mode in non-DGP modules. DGP doesn't compile with latest language version so
            // progressive mode is not appropriate.
            progressiveMode = true

            freeCompilerArgs.add("-Xstrict-equality-for-structural-classes")
        }
    }
}

testing {
    suites {
        withType<JvmTestSuite> {
            useJUnitJupiter(versionCatalog.findVersion("junit").get().requiredVersion)
        }
        register<JvmTestSuite>("multiJvmTest") {
            targets {
                @Suppress("MagicNumber")
                setOf(17, 21, 25).forEach {
                    register("testJvm$it") {
                        testTask {
                            javaLauncher = javaToolchains.launcherFor {
                                languageVersion = JavaLanguageVersion.of(it)
                            }
                            classpath = tasks.test.get().classpath
                            testClassesDirs = tasks.test.get().testClassesDirs
                        }
                    }
                }
            }
        }
    }
}

java {
    withSourcesJar()
    if (project.moduleName !in setOf("detekt-gradle-plugin", "detekt-test-junit")) {
        // DGP uses different versions of kotlin-gradle-api in test runtime and compile time
        consistentResolution {
            useCompileClasspathVersions()
        }
    }
}

// These projects are still allowed to have kotlin-analysis-api-implementation on their compile classpath, until this is fixed: https://github.com/detekt/detekt/issues/9978
val permittedProjectsForAaImplementation = setOf(
    "detekt-core",
    "detekt-rules",
)

// These are runtime Analysis API dependencies that must not be used on the compile classpath (see https://youtrack.jetbrains.com/issue/KT-61404/Analysis-API-implement-proper-library-publishing-structure and https://youtrack.jetbrains.com/issue/KT-85528/Move-diagnostic-classes-out-of-analysis-api-fir)
val runtimeOnlyAaDependencies = setOf(
    "kotlin-analysis-api-implementation",
    "kotlin-analysis-api-intellij-implementation-components",
    "kotlin-analysis-api-standalone-implementation",
)

configurations.named("compileClasspath") {
    resolutionStrategy.eachDependency {
        if (
            requested.group == "org.jetbrains.kotlin" &&
            requested.name in runtimeOnlyAaDependencies &&
            project.moduleName !in permittedProjectsForAaImplementation
        ) {
            error("Usage of ${requested.group}:${requested.name} is forbidden in compileClasspath configuration.")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = jvmMajorVersion
}

val testKotlin = providers.gradleProperty("detekt.testKotlin").orNull?.let(::KotlinRelease)
if (testKotlin != null && project.name == moduleName && !isGradlePlugin) {
    val testUtils = files(rootDir.resolve("detekt-core/versions/${testKotlin.node}/build/classes/kotlin/testUtils"))
        .builtBy(":detekt-core:${testKotlin.node}:testUtilsClasses")
    configurations.testRuntimeClasspath {
        disableConsistentResolution()
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-analysis-api")) {
                useVersion(testKotlin.artifact)
            }
        }
    }
    tasks.withType<Test>().configureEach {
        classpath = testUtils + classpath
    }
}

if (!isGradlePlugin) {
    mavenPublishing {
        configure(KotlinJvm(JavadocJar.Empty(), SourcesJar.Sources()))
    }
}
