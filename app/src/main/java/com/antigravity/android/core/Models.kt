package com.antigravity.android.core

/**
 * Execution backend used to enter the Linux root filesystem.
 */
enum class RuntimeMode(val displayName: String, val requiresRoot: Boolean) {
    PROOT("PRoot (No Root)", requiresRoot = false),
    CHROOT("Chroot (Root)", requiresRoot = true),
}

/**
 * Represents a host-to-guest bind mount inside the Linux environment.
 */
data class BindMount(
    val hostPath: String,
    val guestPath: String,
    val readOnly: Boolean = false,
) {
    fun validate(): Result<Unit> {
        if (hostPath.isBlank() || guestPath.isBlank()) {
            return Result.failure(IllegalArgumentException("Bind mount paths must not be blank"))
        }
        if (!hostPath.startsWith("/")) {
            return Result.failure(IllegalArgumentException("Host path must be absolute: $hostPath"))
        }
        if (!guestPath.startsWith("/")) {
            return Result.failure(IllegalArgumentException("Guest path must be absolute: $guestPath"))
        }
        return Result.success(Unit)
    }

    /**
     * Returns true when an Android shared storage path is mapped directly onto a Linux home directory.
     * Shared storage (FUSE/exFAT/noexec) breaks symlinks, Unix sockets, and POSIX permissions.
     */
    fun isUnsafeSharedStorageAsHome(username: String = "user"): Boolean {
        val normalizedGuest = guestPath.trimEnd('/')
        val normalizedHost = hostPath.trimEnd('/')
        val isHomeDir = normalizedGuest == "/home/$username" || normalizedGuest == "/root"
        val isSharedStorage = normalizedHost.startsWith("/sdcard") ||
            normalizedHost.startsWith("/storage/emulated/") ||
            normalizedHost.startsWith("/mnt/media_rw/")
        return isHomeDir && isSharedStorage
    }
}

/**
 * Configuration for the hybrid Linux container layout:
 * - App-private ext4/f2fs directory is mounted as `/home/<username>`
 * - Android shared storage folder is mounted inside `/home/<username>/projects`
 */
data class ContainerConfig(
    val rootfsPath: String,
    val privateHomePath: String,
    val sharedProjectsHostPath: String = "/storage/emulated/0/Projects",
    val username: String = "user",
    val display: String = ":1",
    val mode: RuntimeMode = RuntimeMode.PROOT,
    val distro: DistroId = DistroId.ALPINE,
    val vncPort: Int = 5901,
    val vncResolution: String = "1280x720",
    val dnsServers: List<String> = listOf("1.1.1.1", "8.8.8.8"),
    val extraMounts: List<BindMount> = emptyList(),
) {
    val distroProfile: DistroProfile
        get() = DistroProfile.forId(distro)

    val guestHomePath: String
        get() = "/home/$username"

    val guestProjectsPath: String
        get() = "$guestHomePath/projects"

    /**
     * Builds the ordered list of bind mounts for the hybrid storage layout.
     */
    fun resolvedMounts(): List<BindMount> {
        val baseMounts = listOf(
            BindMount(hostPath = "/dev", guestPath = "/dev"),
            BindMount(hostPath = "/dev/pts", guestPath = "/dev/pts"),
            BindMount(hostPath = "/proc", guestPath = "/proc"),
            BindMount(hostPath = "/sys", guestPath = "/sys"),
            BindMount(hostPath = privateHomePath, guestPath = guestHomePath),
            BindMount(hostPath = sharedProjectsHostPath, guestPath = guestProjectsPath),
        )
        return baseMounts + extraMounts
    }

    fun validate(): Result<Unit> {
        if (!rootfsPath.startsWith("/")) {
            return Result.failure(IllegalArgumentException("rootfsPath must be absolute: $rootfsPath"))
        }
        if (username.isBlank() || username.contains("/")) {
            return Result.failure(IllegalArgumentException("Invalid username: $username"))
        }
        if (vncPort !in 1..65535) {
            return Result.failure(IllegalArgumentException("Invalid VNC port: $vncPort"))
        }
        val seenGuestPaths = mutableSetOf<String>()
        for (mount in resolvedMounts()) {
            mount.validate().getOrElse { return Result.failure(it) }
            if (mount.isUnsafeSharedStorageAsHome(username)) {
                return Result.failure(
                    IllegalArgumentException(
                        "Refusing to mount shared storage (${mount.hostPath}) directly as ${mount.guestPath}; " +
                            "use a subfolder like $guestProjectsPath instead."
                    )
                )
            }
            val normalizedGuest = mount.guestPath.trimEnd('/').ifEmpty { "/" }
            if (!seenGuestPaths.add(normalizedGuest)) {
                return Result.failure(
                    IllegalArgumentException("Duplicate guest mount path: ${mount.guestPath}")
                )
            }
        }
        return Result.success(Unit)
    }
}
