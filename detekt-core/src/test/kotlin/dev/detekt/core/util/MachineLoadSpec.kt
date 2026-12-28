package dev.detekt.core.util

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

class MachineLoadSpec {

    private val processors = Runtime.getRuntime().availableProcessors()

    @Test
    fun `the cpu time of the own process is not counted as other processes`() {
        val load = MachineLoad()

        load.record("Analyzer", SECOND, load = 1.0, ownCpuNanos = SECOND / 4, freeBytes = 500)
        load.record("Analyzer", SECOND, load = 0.0, ownCpuNanos = SECOND / 4, freeBytes = 300)

        val usage = checkNotNull(load.usageIn("Analyzer"))
        assertThat(usage.otherCores).isCloseTo((processors - 0.25) / 2, within(0.001))
        assertThat(usage.leastFreeBytes).isEqualTo(300L)
    }

    @Test
    fun `the total covers every stage`() {
        val load = MachineLoad()

        load.record("Parsing", SECOND, load = 1.0, ownCpuNanos = 0, freeBytes = 200)
        load.record("Analyzer", SECOND * 3, load = 0.0, ownCpuNanos = 0, freeBytes = 900)

        val total = checkNotNull(load.total())
        assertThat(total.otherCores).isCloseTo(processors / 4.0, within(0.001))
        assertThat(total.leastFreeBytes).isEqualTo(200L)
    }

    @Test
    fun `an unavailable load records nothing`() {
        val load = MachineLoad()

        load.record("Analyzer", SECOND, load = -1.0, ownCpuNanos = 0, freeBytes = 200)
        load.record("Analyzer", SECOND, load = Double.NaN, ownCpuNanos = 0, freeBytes = 200)

        assertThat(load.usageIn("Analyzer")).isNull()
        assertThat(load.total()).isNull()
    }

    private companion object {
        const val SECOND = 1_000_000_000L
    }
}
