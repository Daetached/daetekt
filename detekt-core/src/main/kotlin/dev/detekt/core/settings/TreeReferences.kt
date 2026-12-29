package dev.detekt.core.settings

import com.intellij.lang.ASTNode
import com.intellij.psi.impl.source.PsiFileImpl
import dev.detekt.core.util.Profiler
import org.jetbrains.kotlin.psi.KtFile
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal class TreeReferences {
    private val trees: Field? = try {
        PsiFileImpl::class.java.getDeclaredField("myTrees").apply { isAccessible = true }
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private val strongReferences: Method? = try {
        trees?.type?.getDeclaredMethod("switchToStrongRefs")?.apply { isAccessible = true }
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: SecurityException) {
        null
    }

    @Volatile
    private var usable = System.getProperty(DISABLED_PROPERTY) != "true"

    fun bind(file: KtFile) {
        val field = trees
        val method = strongReferences
        if (field == null || method == null || !usable) return
        file.calcTreeElement()
        try {
            val current = field.get(file)
            val strong = current?.let { method.invoke(it) }
            if (strong != null && strong !== current) field.set(file, strong)
        } catch (_: ReflectiveOperationException) {
            usable = false
        }
    }

    fun bind(files: List<KtFile>, threads: Int, profiler: Profiler) {
        val next = AtomicInteger()
        val worker = Callable {
            profiler.worker { generateSequence { files.getOrNull(next.getAndIncrement()) }.forEach(::parse) }
        }
        if (threads <= 1) {
            worker.call()
            return
        }
        val pool = Executors.newFixedThreadPool(threads) { Thread(it, "detekt-parse").apply { isDaemon = true } }
        try {
            pool.invokeAll(List(threads) { worker }).forEach { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    private fun parse(file: KtFile) {
        bind(file)
        parseBodies(file.node)
    }

    private fun parseBodies(node: ASTNode) {
        var child = node.firstChildNode
        while (child != null) {
            parseBodies(child)
            child = child.treeNext
        }
    }

    private companion object {
        const val DISABLED_PROPERTY = "detekt.spineTreeReferences"
    }
}
