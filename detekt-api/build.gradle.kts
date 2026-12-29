import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask

plugins {
    id("module")
    id("public-api")
    id("java-test-fixtures")
    id("com.github.gmazzo.buildconfig") version "6.1.2"
}

formerly("detekt-metrics", "detekt-parser", "detekt-psi-utils", "detekt-tooling", "detekt-utils")

dependencies {
    api(libs.kotlin.analysisApiSurface)
    api(libs.kotlin.analysisApiIntellijApiSurfaceComponents)
    implementation(libs.kotlin.analysisApiFirDiagnostics)

    runtimeOnly(libs.kotlin.analysisApiImplementation)

    testImplementation(projects.detektTest)
    testImplementation(projects.detektTestJunit)
    testImplementation(libs.assertj.core)
    testCompileOnly(libs.jetbrains.annotations)

    testFixturesApi(libs.kotlin.analysisApiSurface)
    testFixturesImplementation(projects.detektTest)
}

detekt {
    config.from("config/detekt.yml")
}

buildConfig {
    packageName("dev.detekt.detekt_api")
    buildConfigField("DETEKT_VERSION", Versions.DETEKT)
}

tasks {
    withType<Detekt>().configureEach {
        exclude("dev/detekt/detekt_api/BuildConfig.kt")
    }
    withType<DetektCreateBaselineTask>().configureEach {
        exclude("dev/detekt/detekt_api/BuildConfig.kt")
    }
}

val javaComponent = components["java"] as AdhocComponentWithVariants
listOf(configurations.testFixturesApiElements, configurations.testFixturesRuntimeElements).forEach { config ->
    config.configure {
        javaComponent.withVariantsFromConfiguration(this) {
            skip()
        }
    }
}

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        filters {
            exclude {
                byNames.add("dev.detekt.api.internal.**")
                byNames.add("dev.detekt.metrics.**")
                byNames.add("dev.detekt.parser.**")
                byNames.add("dev.detekt.tooling.internal.**")
                byNames.add("dev.detekt.utils.**")
            }
        }
    }
}
