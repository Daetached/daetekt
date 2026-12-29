import org.gradle.api.provider.Provider
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.CommandLineArgumentProvider

private const val FLAG_SINCE = 23

class UnsafeMemoryAccess(private val launcher: Provider<JavaLauncher>) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> {
        val version = launcher.orNull?.metadata?.languageVersion?.asInt() ?: Runtime.version().feature()
        return if (version >= FLAG_SINCE) listOf("--sun-misc-unsafe-memory-access=allow") else emptyList()
    }
}
