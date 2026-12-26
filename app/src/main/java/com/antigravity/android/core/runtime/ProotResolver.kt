package com.antigravity.android.core.runtime

import java.io.File

/**
 * Resolves the `proot` executable path across app-bundled native libraries,
 * app-private `bin/`, and common system locations.
 */
object ProotResolver {

    private val SYSTEM_CANDIDATES = listOf(
        "/system/bin/proot",
        "/system/xbin/proot",
        "/data/local/bin/proot",
    )

    /**
     * Returns the absolute path to an executable `proot` binary, or `null` if none is available.
     */
    fun resolve(
        nativeLibraryDir: String? = null,
        filesDir: File? = null,
        extraPaths: List<String> = SYSTEM_CANDIDATES,
    ): String? {
        val candidates = mutableListOf<String>()
        if (!nativeLibraryDir.isNullOrBlank()) {
            candidates.add("$nativeLibraryDir/libproot.so")
            candidates.add("$nativeLibraryDir/proot")
        }
        if (filesDir != null) {
            candidates.add(File(filesDir, "bin/proot").absolutePath)
        }
        candidates.addAll(extraPaths)

        return candidates.firstOrNull { path ->
            val f = File(path)
            f.exists() && f.canExecute()
        }
    }

    /**
     * Checks whether `proot` is available anywhere on the device for this app.
     */
    fun isAvailable(
        nativeLibraryDir: String? = null,
        filesDir: File? = null,
    ): Boolean = resolve(nativeLibraryDir = nativeLibraryDir, filesDir = filesDir) != null
}
