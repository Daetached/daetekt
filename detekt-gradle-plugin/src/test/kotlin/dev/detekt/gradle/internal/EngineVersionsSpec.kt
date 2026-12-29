package dev.detekt.gradle.internal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class EngineVersionsSpec {

    private val versions = EngineVersions(listOf("2.5.0", "2.5.20-Beta1"))

    @Test
    fun `picks the engine of the same Kotlin version`() {
        assertThat(versions.engineFor("2.2.0", "2.5.0")).isEqualTo("2.2.0-dae.2.5.0")
        assertThat(versions.engineFor("2.2.0", "2.5.20-Beta1")).isEqualTo("2.2.0-dae.2.5.20")
        assertThat(versions.engineFor("2.2.0", "2.5.20")).isEqualTo("2.2.0-dae.2.5.20")
    }

    @Test
    fun `picks the next newer engine for a Kotlin version without its own`() {
        assertThat(versions.engineFor("2.2.0", "2.4.21")).isEqualTo("2.2.0-dae.2.5.0")
        assertThat(versions.engineFor("2.2.0", "2.5.10")).isEqualTo("2.2.0-dae.2.5.20")
    }

    @Test
    fun `picks the newest engine for a Kotlin version that is newer than all of them`() {
        assertThat(versions.engineFor("2.2.0", "2.6.0")).isEqualTo("2.2.0-dae.2.5.20")
    }

    @Test
    fun `picks the newest stable engine when the Kotlin version is unknown`() {
        assertThat(versions.engineFor("2.2.0", null)).isEqualTo("2.2.0-dae.2.5.0")
        assertThat(versions.engineFor("2.2.0", "unknown")).isEqualTo("2.2.0-dae.2.5.0")
    }

    @Test
    fun `keeps an engine that was chosen by hand`() {
        assertThat(versions.engineFor("2.2.0-dae.2.5.0", "2.5.20")).isEqualTo("2.2.0-dae.2.5.0")
        assertThat(versions.engineFor("2.0.0-dae.1", "2.5.20")).isEqualTo("2.0.0-dae.1")
    }

    @Test
    fun `keeps the snapshot suffix at the end`() {
        assertThat(versions.engineFor("main-SNAPSHOT", "2.5.0")).isEqualTo("main-dae.2.5.0-SNAPSHOT")
        assertThat(versions.kotlinOf("main-dae.2.5.20-SNAPSHOT")).isEqualTo("2.5.20-Beta1")
    }

    @Test
    fun `knows the full Kotlin version of an engine`() {
        assertThat(versions.kotlinOf("2.2.0-dae.2.5.20")).isEqualTo("2.5.20-Beta1")
        assertThat(versions.kotlinOf("2.2.0-dae.2.5.0")).isEqualTo("2.5.0")
        assertThat(versions.kotlinOf("2.2.0-dae.2.4.21")).isEqualTo("2.4.21")
    }
}
