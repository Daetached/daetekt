plugins {
    id("module")
}

val kotlinRelease = kotlinReleases().single { it.node == project.name }
val publishedGroup = "me.daecole.daetekt"

extensions.add(KotlinRelease::class, "kotlinRelease", kotlinRelease)

group = "$publishedGroup.$moduleName"
version = Versions.engine(kotlinRelease)

base {
    archivesName = moduleName
}

mavenPublishing {
    coordinates(publishedGroup, moduleName, version.toString())
}

tasks.named("prepareMavenCentralPublishing") {
    setProperty("version", Versions.currentOrSnapshot())
}

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-analysis-api")) {
            useVersion(kotlinRelease.artifact)
        }
    }
}

val testUtils = sourceSets.create("testUtils") {
    compileClasspath = configurations.testRuntimeClasspath.get()
}

kotlin.sourceSets.named(testUtils.name) {
    kotlin.srcDir(rootDir.resolve("detekt-test/src/utils"))
}

dependencies {
    testUtils.implementationConfigurationName(versionCatalogs.named("libs").findLibrary("jetbrains-annotations").get())
}

sourceSets.test {
    runtimeClasspath = testUtils.output + runtimeClasspath
}

tasks.withType<Test>().configureEach {
    workingDir = rootDir.resolve(moduleName)
}
