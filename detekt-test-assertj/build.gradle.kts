plugins {
    id("module")
    id("public-api")
}

dependencies {
    compileOnly(projects.detektApi)
    api(libs.assertj.coreMinimum)

    testImplementation(testFixtures(projects.detektApi))
    testImplementation(projects.detektTest)
    testImplementation(libs.opentest4j)
}
