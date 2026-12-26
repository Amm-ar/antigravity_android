package com.antigravity.android.core

/**
 * Supported Linux distribution profiles.
 * Alpine Linux is the default due to its small footprint and fast setup.
 */
enum class DistroId(val displayName: String) {
    ALPINE("Alpine Linux"),
    UBUNTU("Ubuntu"),
    CUSTOM("Custom"),
}

/**
 * Describes a Linux distribution's runtime defaults and Openbox + VNC bootstrap commands.
 */
data class DistroProfile(
    val id: DistroId,
    val displayName: String,
    val defaultShell: String,
    val packageManager: String,
    val installPrefix: String,
    val openboxVncInstallCommand: String,
    val description: String,
) {
    /**
     * Generates a package install command using this distribution's package manager.
     */
    fun buildInstallCommand(vararg packages: String): String {
        val cleaned = packages.map { it.trim() }.filter { it.isNotEmpty() }
        require(cleaned.isNotEmpty()) { "At least one package name is required" }
        return "$installPrefix ${cleaned.joinToString(" ")}"
    }

    companion object {
        val ALPINE = DistroProfile(
            id = DistroId.ALPINE,
            displayName = "Alpine Linux (Default)",
            defaultShell = "/bin/ash -l",
            packageManager = "apk",
            installPrefix = "apk add --no-cache",
            openboxVncInstallCommand = "apk add --no-cache openbox tigervnc xterm dbus font-dejavu",
            description = "Ultra-light musl-based rootfs with fast Openbox + TigerVNC setup.",
        )

        val UBUNTU = DistroProfile(
            id = DistroId.UBUNTU,
            displayName = "Ubuntu",
            defaultShell = "/bin/bash -l",
            packageManager = "apt",
            installPrefix = "apt-get install -y",
            openboxVncInstallCommand = "apt-get update && apt-get install -y openbox tigervnc-standalone-server xterm dbus-x11 fonts-dejavu",
            description = "Broad glibc package compatibility for desktop apps and Electron.",
        )

        val CUSTOM = DistroProfile(
            id = DistroId.CUSTOM,
            displayName = "Custom Rootfs",
            defaultShell = "/bin/sh -l",
            packageManager = "sh",
            installPrefix = "# install package:",
            openboxVncInstallCommand = "# Install openbox, tigervnc (Xvnc), and xterm inside your custom rootfs",
            description = "Bring your own extracted rootfs tarball.",
        )

        val ALL: List<DistroProfile> = listOf(ALPINE, UBUNTU, CUSTOM)

        fun forId(id: DistroId): DistroProfile = when (id) {
            DistroId.ALPINE -> ALPINE
            DistroId.UBUNTU -> UBUNTU
            DistroId.CUSTOM -> CUSTOM
        }
    }
}
