plugins {
    id("module")
    id("public-api")
}

dependencies {
    api(libs.junit.jupiterApi)
    implementation(projects.detektTest)

    testImplementation(libs.kotlin.analysisApiSurface)
}
