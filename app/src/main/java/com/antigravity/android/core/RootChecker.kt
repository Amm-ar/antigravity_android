package com.antigravity.android.core

import java.io.File

/**
 * Detects whether root (`su`) is available on the device so Chroot can be auto-selected.
 */
object RootChecker {

    private val COMMON_SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/system/sd/xbin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
    )

    /**
     * Checks common `su` binary locations without executing a blocking shell prompt.
     */
    fun isRootAvailable(suPaths: List<String> = COMMON_SU_PATHS): Boolean {
        return suPaths.any { path ->
            val file = File(path)
            file.exists() && file.canExecute()
        }
    }

    /**
     * Returns [RuntimeMode.CHROOT] when root is detected, otherwise [RuntimeMode.PROOT].
     */
    fun recommendedMode(rootAvailable: Boolean = isRootAvailable()): RuntimeMode {
        return if (rootAvailable) RuntimeMode.CHROOT else RuntimeMode.PROOT
    }
}
