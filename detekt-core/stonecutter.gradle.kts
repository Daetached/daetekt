@file:Suppress("StringLiteralDuplication")

stonecutter active "k2-5-20"

val generatedConfig = configurations.dependencyScope("generatedConfig")
val generatedConfigFiles = configurations.resolvable("generatedConfigFiles") { extendsFrom(generatedConfig) }
val generatedDeprecations = configurations.dependencyScope("generatedDeprecations")
val generatedDeprecationsFiles = configurations.resolvable("generatedDeprecationsFiles") {
    extendsFrom(generatedDeprecations)
}

dependencies {
    generatedConfig(projects.detektRulesComments) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesComplexity) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesCoroutines) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesEmptyBlocks) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesExceptions) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesNaming) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesPerformance) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesPotentialBugs) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesStandardLibrary) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.detektRulesStyle) { targetConfiguration = "generatedConfig" }
    generatedDeprecations(projects.detektRulesComments) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesComplexity) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesCoroutines) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesEmptyBlocks) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesKtlintWrapper) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesExceptions) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesLibraries) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesNaming) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesPerformance) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesPotentialBugs) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesRuleauthors) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesStandardLibrary) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.detektRulesStyle) { targetConfiguration = "generatedDeprecations" }
}

val defaultConfig = layout.projectDirectory.file("src/main/resources/default-detekt-config.yml").asFile
val deprecationList = layout.projectDirectory.file("src/main/resources/deprecation.properties").asFile

val generateDefaultDetektConfig = tasks.register("generateDefaultDetektConfig") {
    inputs.files(generatedConfigFiles)
        .withPropertyName(generatedConfig.name)
        .withPathSensitivity(PathSensitivity.RELATIVE)

    val output = defaultConfig
    outputs.file(output)

    doLast {
        output.outputStream().use { outputStream ->
            outputStream.writer().use { writer ->
                writer.write(
                    """
                        config:
                          validation: true
                          warningsAsErrors: false
                          checkExhaustiveness: false
                          # when writing own rules with new properties, exclude the property path e.g.: ['my_rule_set', '.*>.*>[my_property]']
                          excludes: []

                        console-reports:
                          active: true
                          exclude:
                             - 'NotificationReport'
                             - 'IssuesReport'
                             - 'FileBasedIssuesReport'
                          #  - 'LiteIssuesReport'

                    """.trimIndent()
                )
                writer.flush()
                inputs.files.asFileTree.sorted().forEach {
                    outputStream.write('\n'.code)
                    it.inputStream().use { inputStream -> inputStream.copyTo(outputStream) }
                }
            }
        }
    }
}

val generateDeprecationList = tasks.register("generateDeprecationList") {
    inputs.files(generatedDeprecationsFiles)
        .withPropertyName(generatedDeprecations.name)
        .withPathSensitivity(PathSensitivity.RELATIVE)

    val output = deprecationList
    outputs.file(output)

    doLast {
        output.outputStream().use { outputStream ->
            inputs.files.asFileTree.forEach {
                it.inputStream().use { inputStream -> inputStream.copyTo(outputStream) }
            }
        }
    }
}

tasks.register<Exec>("verifyGeneratorOutput") {
    dependsOn(generateDefaultDetektConfig, generateDeprecationList)
    description = "Verifies that generated config files are up-to-date"
    commandLine = listOf("git", "diff", "--quiet", defaultConfig.path, deprecationList.path)
    isIgnoreExitValue = true

    doLast {
        if (executionResult.get().exitValue == 1) {
            throw GradleException(
                "At least one generated configuration file is not up-to-date. " +
                    "You can execute the Gradle tasks generateDefaultDetektConfig and generateDeprecationList " +
                    "to update the generated files and then commit the changes."
            )
        }
    }
}
