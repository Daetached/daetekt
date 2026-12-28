package dev.detekt.core.settings

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SimpleModificationTracker
import org.jetbrains.kotlin.analysis.api.KaImplementationDetail
import org.jetbrains.kotlin.analysis.low.level.api.fir.api.getOrBuildFirFile
import org.jetbrains.kotlin.analysis.low.level.api.fir.file.structure.LLFirInBlockModificationTracker
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirControlFlowGraphOwner
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.psi
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.psi.KtDeclarationWithBody
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtProperty
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Drops the resolved function bodies of files that are done, in batches while no thread analyzes a file. */
@OptIn(KaImplementationDetail::class, DirectDeclarationsAccess::class)
internal class FinishedFiles(fileCount: Int, private val warn: (String) -> Unit) {
    private val batchSize = maxOf(fileCount / BATCHES + 1, SMALLEST_BATCH)
    private val lock = ReentrantReadWriteLock(true)
    private val waiting = ArrayList<KtFile>()

    @Volatile
    private var usable = CompilerInternals.areAvailable

    init {
        if (!usable) warn(UNAVAILABLE)
    }

    fun <R> analyzing(file: KtFile, hasBodies: Boolean, block: () -> R): R {
        val result = lock.read(block)
        if (usable && hasBodies) finish(file)
        return result
    }

    private fun finish(file: KtFile) {
        val batch = synchronized(waiting) {
            waiting += file
            if (waiting.size < batchSize) return
            waiting.toList().also { waiting.clear() }
        }
        lock.write {
            try {
                batch.forEach(::release)
                forgetResolvedCalls(batch.first().project)
            } catch (error: ReflectiveOperationException) {
                usable = false
                warn("$UNAVAILABLE Cause: ${error.cause ?: error}")
            }
        }
    }

    private fun release(file: KtFile) {
        val facade = file.resolutionFacade()
        val resolved = file.getOrBuildFirFile(facade)
        resolved.declarations.forEach(::dropBodies)
        resolved.accept(DropDataFlow)
        CompilerInternals.forgetStructure(facade.useSiteFirSession, file)
    }

    private fun forgetResolvedCalls(project: Project) {
        (LLFirInBlockModificationTracker.getInstance(project) as? SimpleModificationTracker)?.incModificationCount()
    }

    private fun dropBodies(declaration: FirDeclaration) {
        when (declaration) {
            is FirRegularClass -> declaration.declarations.forEach(::dropBodies)

            is FirNamedFunction -> if (declaration.contractDescription == null) dropBody(declaration)

            is FirProperty -> if (!declaration.status.isConst) {
                listOfNotNull(declaration.getter, declaration.setter)
                    .filter { it.body != null }
                    .forEach(::dropBody)
                dropBody(declaration)
            }

            else -> Unit
        }
    }

    private fun dropBody(declaration: FirDeclaration) {
        if (!CompilerInternals.dropBody(declaration)) return
        val code = when (val element = declaration.psi) {
            is KtDeclarationWithBody -> listOf(element.bodyExpression)
            is KtProperty -> listOf(element.initializer, element.delegate)
            else -> emptyList()
        }
        code.forEach { it?.node?.let(CollapsedCode::collapse) }
    }

    private object DropDataFlow : FirVisitorVoid() {
        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
            if (element is FirControlFlowGraphOwner) element.replaceControlFlowGraphReference(null)
            if (element is FirClass) element.replaceStaticControlFlowGraphReference(null)
        }
    }

    private companion object {
        const val BATCHES = 6
        const val SMALLEST_BATCH = 40
        const val UNAVAILABLE = "Resolved function bodies stay in memory until the end of the run."
    }
}

private object CompilerInternals {
    private const val STRUCTURE = "org.jetbrains.kotlin.analysis.low.level.api.fir.file.structure"

    private val dropBody: Method? = find {
        Class.forName("$STRUCTURE.InBlockModificationKt")
            .getDeclaredMethod("invalidateAfterInBlockModification", FirDeclaration::class.java)
    }

    private val structures: Field? = find {
        Class.forName("$STRUCTURE.FileStructureCache").getDeclaredField("cache").apply { isAccessible = true }
    }

    val areAvailable: Boolean = dropBody != null && structures != null

    fun dropBody(declaration: FirDeclaration): Boolean = checkNotNull(dropBody).invoke(null, declaration) == true

    fun forgetStructure(session: Any, file: KtFile) {
        val components = session.javaClass.methods.firstOrNull { it.name.startsWith("getModuleComponents") } ?: return
        val owner = components.apply { isAccessible = true }.invoke(session)
        val cache = owner.javaClass.getMethod("getFileStructureCache").invoke(owner)
        @Suppress("UNCHECKED_CAST")
        (checkNotNull(structures).get(cache) as MutableMap<Any, Any>).remove(file)
    }

    private fun <T : Any> find(member: () -> T): T? =
        try {
            member()
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
}
