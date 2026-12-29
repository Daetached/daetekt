plugins {
    id("module")
    id("generator")
}

val extraDepsToPackage = configurations.register("extraDepsToPackage")
configurations.compileOnly {
    extendsFrom(extraDepsToPackage)
}
configurations.testImplementation {
    extendsFrom(extraDepsToPackage)
}

dependencies {
    compileOnly(projects.detektApi)
    compileOnly(projects.detektPsiUtils)

    extraDepsToPackage(libs.ktlint.ruleEngine) {
        exclude(group = "org.jetbrains.kotlin")
    }
    extraDepsToPackage(libs.ktlint.rulesetStandard) {
        exclude(group = "org.jetbrains.kotlin")
    }
    extraDepsToPackage(libs.ec4j)
    extraDepsToPackage(libs.slf4j.api)

    compileOnly(libs.kotlin.analysisApiIntellijApiSurfaceComponents)
    testImplementation(libs.kotlin.analysisApiIntellijApiSurfaceComponents)
    testImplementation(projects.detektApi)
    testRuntimeOnly(projects.detektPsiUtils)
    testImplementation(projects.detektTest)
    testImplementation(projects.detektTestAssertj)
    testImplementation(projects.detektTestUtils)
    testImplementation(libs.assertj.core)
    testImplementation(libs.classgraph)
    testImplementation(libs.snakeyaml.engine)

    testRuntimeOnly(libs.slf4j.nop)
    testCompileOnly(libs.jetbrains.annotations)

    extraDepsToPackage(libs.slf4j.nop)
}

tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.INCLUDE // allow duplicates
    dependsOn(extraDepsToPackage)
    from({ extraDepsToPackage.get().map { zipTree(it) } })
}

tasks.named("generateConfig") {
    val ktlintVersion = libs.versions.ktlint
    inputs.property("ktlintVersion", ktlintVersion)
    doLast {
        outputs.files.asFileTree.forEach {
            if (it.isFile) {
                it.writeText(it.readText().replace("<ktlintVersion/>", ktlintVersion.get()))
            }
        }
    }
}
