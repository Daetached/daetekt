plugins {
    id("jacoco-report-aggregation")
}

reporting {
    reports {
        create<JacocoCoverageReport>("jacocoMergedTestReport") {
            testSuiteName = "test"
            reportTask {
                dependsOn(":detekt-core:generateDefaultDetektConfig", ":detekt-core:generateDeprecationList")
            }
        }
        create<JacocoCoverageReport>("jacocoMergedFunctionalTestReport") {
            testSuiteName = "functionalTest"
            reportTask {
                dependsOn(
                    ":detekt-core:generateDefaultDetektConfig",
                    ":detekt-core:generateDeprecationList",
                    ":detekt-rules:copyConfigToResources",
                    ":detekt-rules-ktlint-wrapper:copyConfigToResources",
                    ":detekt-rules-libraries:copyConfigToResources",
                    ":detekt-rules-ruleauthors:copyConfigToResources",
                )
            }
        }
    }
}

jacoco.toolVersion = libs.versions.jacoco.get()

val newestNode = kotlinReleases().last().node

dependencies {
    jacocoAggregation("me.daecole.daetekt:detekt-gradle-plugin")
    jacocoAggregation(projects.detektApi)
    jacocoAggregation(project(":detekt-cli:$newestNode"))
    jacocoAggregation(project(":detekt-core:$newestNode"))
    jacocoAggregation(projects.detektGenerator)
    jacocoAggregation(projects.detektReports)
    jacocoAggregation(projects.detektReportComplexity)
    jacocoAggregation(projects.detektReportStatistics)
    jacocoAggregation(projects.detektRules)
    jacocoAggregation(projects.detektRulesKtlintWrapper)
    jacocoAggregation(projects.detektRulesLibraries)
    jacocoAggregation(projects.detektRulesRuleauthors)
    jacocoAggregation(projects.detektTest)
}
