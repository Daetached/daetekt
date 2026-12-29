plugins {
    id("module")
    id("generator")
}

dependencies {
    compileOnly(projects.detektApi)

    testImplementation(projects.detektApi)
    testImplementation(projects.detektTest)
    testImplementation(projects.detektTestAssertj)
    testImplementation(projects.detektTestJunit)
    testImplementation(libs.assertj.core)
}
