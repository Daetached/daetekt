import com.gradle.develocity.agent.gradle.test.DevelocityTestConfiguration
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask

plugins {
    id("engine")
    id("com.github.gmazzo.buildconfig") version "6.1.2"
}

dependencies {
    api(projects.detektApi)
    api(projects.detektTooling)
    implementation(kotlinRelease.library(libs.kotlin.analysisApiImplementation))
    compileOnly(kotlinRelease.library(libs.kotlin.analysisApiIntellijImplementationComponents))
    implementation(kotlinRelease.library(libs.kotlin.analysisApiIntellijApiSurfaceComponents))
    api(kotlinRelease.library(libs.kotlin.analysisApiSurface))
    implementation(kotlinRelease.library(libs.kotlin.analysisApiStandaloneSurface))
    implementation(libs.snakeyaml.engine)
    implementation(projects.detektParser)
    implementation(projects.detektSuppressors)
    implementation(projects.detektUtils)

    testRuntimeOnly(projects.detektRules)
    runtimeOnly(projects.detektMetrics)
    testImplementation(projects.detektReportHtml)
    testImplementation(projects.detektReportMarkdown)
    testImplementation(projects.detektReportCheckstyle)
    testImplementation(projects.detektReportSarif)
    testImplementation(projects.detektTest)
    testImplementation(projects.detektTestJunit)
    testImplementation(projects.detektTestUtils)
    testImplementation(testFixtures(projects.detektApi))
    testImplementation(libs.classgraph)
    testImplementation(libs.assertj.core)
    testCompileOnly(libs.jetbrains.annotations)
    testRuntimeOnly(libs.slf4j.simple)
}

buildConfig {
    packageName("dev.detekt.detekt_core")
    buildConfigField("KOTLIN_VERSION", kotlinRelease.artifact)
}

tasks.withType<Detekt>().configureEach {
    exclude("dev/detekt/detekt_core/BuildConfig.kt")
}

tasks.withType<DetektCreateBaselineTask>().configureEach {
    exclude("dev/detekt/detekt_core/BuildConfig.kt")
}

tasks.matching { it.name in setOf("processResources", "sourcesJar", "stonecutterGenerate") }.configureEach {
    dependsOn(":detekt-core:generateDefaultDetektConfig", ":detekt-core:generateDeprecationList")
}

tasks.register<Test>("stressTest") {
    description = "Runs the opt-in multi-session stress tests. Not part of check."
    group = "verification"
    useJUnitPlatform { includeTags("stress") }
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("detekt.stress", "true")
    val stressLibraries = configurations.testRuntimeClasspath.map { runtimeClasspath ->
        runtimeClasspath.files
            .filter { file -> listOf("kotlin-stdlib", "assertj-core", "junit-jupiter-api").any(file.name::startsWith) }
            .joinToString(File.pathSeparator) { it.absolutePath }
    }
    doFirst {
        systemProperty("detekt.stress.libraries", stressLibraries.get())
    }
    outputs.upToDateWhen { false }
}

tasks.withType<Test>().matching { it.name == "stressTest" }.configureEach {
    maxParallelForks = 1
    configure<DevelocityTestConfiguration> {
        testRetry {
            maxRetries = 0
        }
    }
}
