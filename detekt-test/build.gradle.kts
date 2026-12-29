plugins {
    id("module")
    id("public-api")
}

formerly("detekt-test-utils")

dependencies {
    api(projects.detektApi)
    api(libs.kotlin.analysisApiSurface)
    api(libs.kotlin.analysisApiIntellijApiSurfaceComponents)
    implementation(libs.jetbrains.annotations)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlin.analysisApiStandaloneSurface)
    runtimeOnly(libs.kotlin.analysisApiStandaloneImplementation)

    testImplementation(libs.assertj.core)
    testImplementation(projects.detektTestJunit)
}

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        filters {
            exclude {
                byNames.add("dev.detekt.test.utils.internal.**")
            }
        }
    }
}
