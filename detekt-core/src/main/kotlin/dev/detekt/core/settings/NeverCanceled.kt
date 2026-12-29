package dev.detekt.core.settings

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.impl.CoreProgressManager

/** Skips the check for a canceled task, which Kotlin makes at every step for its IDE. Nothing cancels a detekt run. */
internal object NeverCanceled : CoreProgressManager() {
    override fun doCheckCanceled() = Unit

    fun install() {
        try {
            ProgressManager::class.java.getDeclaredField("ourInstance").apply { isAccessible = true }.set(null, this)
        } catch (_: ReflectiveOperationException) {
            return
        } catch (_: SecurityException) {
            return
        }
    }
}
