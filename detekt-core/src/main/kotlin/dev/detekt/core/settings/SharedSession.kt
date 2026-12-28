package dev.detekt.core.settings

import com.intellij.mock.MockProject
import com.intellij.psi.impl.file.impl.JavaFileManager
import org.jetbrains.kotlin.analysis.api.KaPlatformInterface
import org.jetbrains.kotlin.analysis.api.platform.java.KotlinJavaModuleAccessibilityChecker
import org.jetbrains.kotlin.analysis.api.platform.java.KotlinJavaModuleAnnotationsProvider
import org.jetbrains.kotlin.analysis.api.platform.packages.KotlinPackagePartProviderFactory
import org.jetbrains.kotlin.load.kotlin.PackagePartProvider
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.Collections

internal object SharedSession {
    const val PROPERTY = "detekt.sharedSession"

    val isAllowed: Boolean
        get() = System.getProperty(PROPERTY) != "false"

    @OptIn(KaPlatformInterface::class)
    fun guard(project: MockProject): Boolean {
        val lock = Any()
        return try {
            guardFileManager(project.getService(JavaFileManager::class.java), lock)
            guardService(project, KotlinPackagePartProviderFactory::class.java, lock)
            guardService(project, KotlinJavaModuleAccessibilityChecker::class.java, lock)
            guardService(project, KotlinJavaModuleAnnotationsProvider::class.java, lock)
            true
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun guardFileManager(manager: JavaFileManager, lock: Any) {
        val classes = accessible(manager, "topLevelClassesCache")
        val providers = accessible(manager, "packagePartProviders")
        val guardedProviders = (providers.get(manager) as List<*>).filterNotNull().map { guarded(it, lock) }
        classes.set(manager, Collections.synchronizedMap(HashMap<Any?, Any?>(classes.get(manager) as Map<*, *>)))
        providers.set(manager, guardedProviders)
    }

    private fun accessible(owner: Any, name: String): Field =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }

    private fun <T : Any> guardService(project: MockProject, service: Class<T>, lock: Any) {
        val original = project.getService(service) ?: throw ClassNotFoundException(service.name)
        val replacement = service.cast(guarded(original, lock))
        project.picoContainer.unregisterComponent(service.name)
        project.registerService(service, replacement)
    }

    private fun guarded(target: Any, lock: Any): Any {
        val interfaces = generateSequence<Class<*>>(target.javaClass) { it.superclass }
            .flatMap { it.interfaces.asSequence() }
            .distinct()
            .toList()
            .toTypedArray()
        return Proxy.newProxyInstance(target.javaClass.classLoader, interfaces) { _, method, arguments ->
            val result = synchronized(lock) {
                try {
                    @Suppress("SpreadOperator")
                    method.invoke(target, *(arguments ?: emptyArray()))
                } catch (error: InvocationTargetException) {
                    throw error.targetException
                }
            }
            if (result is PackagePartProvider) guarded(result, lock) else result
        }
    }
}
