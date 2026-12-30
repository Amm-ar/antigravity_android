package com.antigravity.android.core

import android.content.Context

/**
 * Lightweight SharedPreferences-backed persistence for NeonDeck container settings.
 * Zero extra dependencies.
 */
class ConfigStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class SavedSettings(
        val distro: DistroId,
        val mode: RuntimeMode,
        val username: String,
        val sharedProjectsPath: String,
        val dns: String,
        val vncPort: Int,
        val vncResolution: String,
    )

    fun load(defaultMode: RuntimeMode): SavedSettings {
        val distroName = prefs.getString(KEY_DISTRO, DistroId.ALPINE.name)
        val distro = runCatching { DistroId.valueOf(distroName ?: "") }.getOrDefault(DistroId.ALPINE)

        val modeName = prefs.getString(KEY_MODE, null)
        val mode = if (modeName != null) {
            runCatching { RuntimeMode.valueOf(modeName) }.getOrDefault(defaultMode)
        } else {
            defaultMode
        }

        return SavedSettings(
            distro = distro,
            mode = mode,
            username = prefs.getString(KEY_USERNAME, "user") ?: "user",
            sharedProjectsPath = prefs.getString(KEY_PROJECTS, "/storage/emulated/0/Projects")
                ?: "/storage/emulated/0/Projects",
            dns = prefs.getString(KEY_DNS, "1.1.1.1, 8.8.8.8") ?: "1.1.1.1, 8.8.8.8",
            vncPort = prefs.getInt(KEY_VNC_PORT, 5901).takeIf { it in 1..65535 } ?: 5901,
            vncResolution = prefs.getString(KEY_VNC_RES, "1280x720") ?: "1280x720",
        )
    }

    fun save(settings: SavedSettings) {
        prefs.edit()
            .putString(KEY_DISTRO, settings.distro.name)
            .putString(KEY_MODE, settings.mode.name)
            .putString(KEY_USERNAME, settings.username)
            .putString(KEY_PROJECTS, settings.sharedProjectsPath)
            .putString(KEY_DNS, settings.dns)
            .putInt(KEY_VNC_PORT, settings.vncPort)
            .putString(KEY_VNC_RES, settings.vncResolution)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "neondeck_config"
        private const val KEY_DISTRO = "distro"
        private const val KEY_MODE = "mode"
        private const val KEY_USERNAME = "username"
        private const val KEY_PROJECTS = "shared_projects_path"
        private const val KEY_DNS = "dns"
        private const val KEY_VNC_PORT = "vnc_port"
        private const val KEY_VNC_RES = "vnc_resolution"
    }
}
