plugins {
    id("module")
    id("generator")
}

formerly(
    "detekt-rules-comments",
    "detekt-rules-complexity",
    "detekt-rules-coroutines",
    "detekt-rules-empty-blocks",
    "detekt-rules-exceptions",
    "detekt-rules-naming",
    "detekt-rules-performance",
    "detekt-rules-potential-bugs",
    "detekt-rules-standard-library",
    "detekt-rules-style",
)

dependencies {
    compileOnly(projects.detektApi)
    api(libs.kotlin.analysisApiSurface)
    api(libs.kotlin.analysisApiIntellijApiSurfaceComponents)
    implementation(libs.kotlin.analysisApiFirDiagnostics)
    implementation(libs.kotlin.analysisApiImplementation)
    implementation(libs.jetbrains.annotations)

    testImplementation(projects.detektApi)
    testImplementation(projects.detektTest)
    testImplementation(projects.detektTestAssertj)
    testImplementation(projects.detektTestJunit)
    testImplementation(libs.assertj.core)
    testImplementation(libs.classgraph)
    testRuntimeOnly(libs.kotlinx.coroutinesTest)
    testCompileOnly(libs.jsr305)
}

detektGeneratorConfig.addConfigToResources = false
