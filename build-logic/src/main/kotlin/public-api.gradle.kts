plugins {
    id("org.jetbrains.dokka")
    kotlin("jvm")
}

dokka {
    dokkaPublications.configureEach {
        failOnWarning = true
    }
}

val requestedTasks: List<String> = generateSequence(gradle) { it.parent }.last().startParameter.taskNames
val documentationTasks = listOf("dokka", "mavenCentral", "generateWebsite", "copyDocumentation")
val needsDokka = providers.environmentVariable("CI").isPresent ||
    requestedTasks.any { task -> documentationTasks.any { task.contains(it, ignoreCase = true) } }

tasks.matching { it.name.startsWith("dokkaGenerate") || it.name.startsWith("logLinkDokka") }.configureEach {
    enabled = needsDokka
}

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
}
