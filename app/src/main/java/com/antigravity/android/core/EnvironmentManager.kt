package com.antigravity.android.core

import java.io.File

/**
 * Manages the app-private directory structure for the hybrid Linux environment.
 */
class EnvironmentManager(private val filesDir: File) {

    val rootfsDir: File
        get() = File(filesDir, "rootfs")

    val privateHomeDir: File
        get() = File(filesDir, "home")

    val resolvConfFile: File
        get() = File(rootfsDir, "etc/resolv.conf")

    fun ensureLayout(config: ContainerConfig): Result<Unit> = runCatching {
        rootfsDir.mkdirs()
        privateHomeDir.mkdirs()
        File(privateHomeDir, "projects").mkdirs()
        File(rootfsDir, "etc").mkdirs()
        resolvConfFile.writeText(CommandBuilder.buildResolvConf(config.dnsServers))
    }

    fun defaultConfig(
        mode: RuntimeMode = RuntimeMode.PROOT,
        sharedProjectsHostPath: String = "/storage/emulated/0/Projects",
    ): ContainerConfig {
        return ContainerConfig(
            rootfsPath = rootfsDir.absolutePath,
            privateHomePath = privateHomeDir.absolutePath,
            sharedProjectsHostPath = sharedProjectsHostPath,
            mode = mode,
        )
    }
}
