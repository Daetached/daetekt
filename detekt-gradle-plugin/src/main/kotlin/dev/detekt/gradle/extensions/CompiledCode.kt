package dev.detekt.gradle.extensions

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal

/**
 * What an earlier step compiled without an error. detekt skips its own check for compiler errors when this is exactly
 * the code it analyzes. That step must run before detekt.
 */
interface CompiledCode {

    @get:Internal
    val sources: ConfigurableFileCollection

    @get:Internal
    val libraries: ConfigurableFileCollection

    @get:Internal
    val classes: ConfigurableFileCollection

    @get:Internal
    val kotlinVersion: Property<String>

    @get:Internal
    val languageVersion: Property<String>

    @get:Internal
    val apiVersion: Property<String>

    @get:Internal
    val freeCompilerArgs: ListProperty<String>
}
