package com.antigravity.android.core.apps

import java.io.File

/**
 * Scans a container rootfs and private home for `.desktop` files and resolves their icon paths.
 */
class AppRegistry(
    private val rootfsDir: File,
    private val privateHomeDir: File,
) {
    private val iconSearchDirs: List<File>
        get() = listOf(
            File(rootfsDir, "usr/share/pixmaps"),
            File(rootfsDir, "usr/share/icons/hicolor/128x128/apps"),
            File(rootfsDir, "usr/share/icons/hicolor/64x64/apps"),
            File(rootfsDir, "usr/share/icons/hicolor/48x48/apps"),
            File(rootfsDir, "usr/share/icons/hicolor/scalable/apps"),
            File(privateHomeDir, ".local/share/icons"),
        )

    private val iconExtensions = listOf("png", "svg", "xpm")

    /**
     * Scans `/usr/share/applications` and `~/.local/share/applications` for launchable apps.
     */
    fun scanInstalledApps(): List<InstalledApp> {
        val dirs = listOf(
            File(rootfsDir, "usr/share/applications"),
            File(rootfsDir, "usr/local/share/applications"),
            File(privateHomeDir, ".local/share/applications"),
        )
        val appsById = linkedMapOf<String, InstalledApp>()
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            val files = dir.listFiles { f -> f.isFile && f.extension == "desktop" } ?: continue
            for (file in files.sortedBy { it.name }) {
                val id = file.nameWithoutExtension
                val parsed = runCatching {
                    DesktopEntryParser.parse(file.readText(), id = id, sourcePath = file.absolutePath)
                }.getOrNull() ?: continue
                val withIcon = parsed.copy(iconPath = resolveIconPath(parsed.iconName))
                appsById[id] = withIcon
            }
        }
        return appsById.values.sortedBy { it.name.lowercase() }
    }

    /**
     * Resolves an icon name (or absolute guest path) to an existing file on disk.
     */
    fun resolveIconPath(iconName: String?): String? {
        if (iconName.isNullOrBlank()) return null
        if (iconName.startsWith("/")) {
            val guestFile = File(rootfsDir, iconName.removePrefix("/"))
            return if (guestFile.isFile) guestFile.absolutePath else null
        }
        for (dir in iconSearchDirs) {
            if (!dir.isDirectory) continue
            val exact = File(dir, iconName)
            if (exact.isFile) return exact.absolutePath
            for (ext in iconExtensions) {
                val candidate = File(dir, "$iconName.$ext")
                if (candidate.isFile) return candidate.absolutePath
            }
        }
        return null
    }
}
