plugins {
    id("module")
}

formerly("detekt-report-checkstyle", "detekt-report-html", "detekt-report-markdown", "detekt-report-sarif")

dependencies {
    compileOnly(projects.detektApi)
    compileOnly(projects.detektReportComplexity)
    implementation(libs.sarif4k)
    implementation(libs.kotlinx.html) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }

    testImplementation(libs.kotlin.analysisApiIntellijApiSurfaceComponents)
    testImplementation(projects.detektTest)
    testImplementation(projects.detektReportComplexity)
    testImplementation(testFixtures(projects.detektApi))
    testImplementation(libs.assertj.core)
}
