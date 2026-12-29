import org.gradle.api.Project
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create

fun Project.formerly(vararg oldNames: String) {
    val newName = moduleName
    extensions.configure<PublishingExtension> {
        oldNames.forEach { oldName ->
            publications.create<MavenPublication>(oldName) {
                groupId = "me.daecole.daetekt"
                artifactId = oldName
                pom.distributionManagement {
                    relocation {
                        artifactId.set(newName)
                    }
                }
            }
        }
    }
}
