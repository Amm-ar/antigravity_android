package com.antigravity.android.core

/**
 * Pure Kotlin command generator for launching PRoot/Chroot shells and Linux desktop apps.
 */
object CommandBuilder {

    /**
     * Generates `/etc/resolv.conf` contents for DNS resolution inside the container.
     */
    fun buildResolvConf(dnsServers: List<String>): String {
        val servers = if (dnsServers.isEmpty()) listOf("1.1.1.1", "8.8.8.8") else dnsServers
        return servers.joinToString(separator = "\n", postfix = "\n") { "nameserver $it" }
    }

    /**
     * Generates the shell command to start the Linux environment using the configured [RuntimeMode].
     */
    fun buildStartCommand(
        config: ContainerConfig,
        guestCommand: String = config.distroProfile.defaultShell,
        prootBinary: String = "proot",
        prootTmpDir: String? = null,
        prootLoaderPath: String? = null,
    ): String {
        config.validate().getOrThrow()
        return when (config.mode) {
            RuntimeMode.PROOT -> buildProotCommand(config, guestCommand, prootBinary, prootTmpDir, prootLoaderPath)
            RuntimeMode.CHROOT -> buildChrootCommand(config, guestCommand)
        }
    }

    /**
     * Generates a PRoot command that requires no root privileges.
     */
    fun buildProotCommand(
        config: ContainerConfig,
        guestCommand: String = config.distroProfile.defaultShell,
        prootBinary: String = "proot",
        prootTmpDir: String? = null,
        prootLoaderPath: String? = null,
    ): String {
        val parts = mutableListOf<String>()
        if (!prootTmpDir.isNullOrBlank()) {
            parts.add("PROOT_TMP_DIR=${shellQuote(prootTmpDir)}")
        }
        if (!prootLoaderPath.isNullOrBlank()) {
            parts.add("PROOT_LOADER=${shellQuote(prootLoaderPath)}")
        }
        parts.addAll(
            listOf(
                shellQuote(prootBinary),
                "--link2symlink",
                "-0",
                "-r", shellQuote(config.rootfsPath),
            )
        )
        for (mount in config.resolvedMounts()) {
            parts.add("-b")
            parts.add(shellQuote("${mount.hostPath}:${mount.guestPath}"))
        }
        parts.addAll(
            listOf(
                "-w", shellQuote(config.guestHomePath),
                "/usr/bin/env", "-i",
                "HOME=${shellQuote(config.guestHomePath)}",
                "USER=${shellQuote(config.username)}",
                "DISPLAY=${shellQuote(config.display)}",
                "XDG_RUNTIME_DIR=/tmp",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "TERM=xterm-256color",
                guestCommand,
            )
        )
        return parts.joinToString(" ")
    }

    /**
     * Generates a rooted chroot command that idempotently bind-mounts the hybrid directories
     * (skipping already-mounted targets) and enters the rootfs.
     */
    fun buildChrootCommand(
        config: ContainerConfig,
        guestCommand: String = config.distroProfile.defaultShell,
    ): String {
        val rootfs = config.rootfsPath.trimEnd('/')
        val mountLines = config.resolvedMounts().map { mount ->
            val target = "$rootfs${mount.guestPath}"
            val bindCmd = "mkdir -p ${shellQuote(target)} && (mountpoint -q ${shellQuote(target)} || mount --bind ${shellQuote(mount.hostPath)} ${shellQuote(target)})"
            if (mount.readOnly) {
                "$bindCmd && mount -o remount,bind,ro ${shellQuote(target)}"
            } else {
                bindCmd
            }
        }
        val shmTarget = "$rootfs/dev/shm"
        val shmLine = "mkdir -p ${shellQuote(shmTarget)} && (mountpoint -q ${shellQuote(shmTarget)} || mount -t tmpfs -o size=256M tmpfs ${shellQuote(shmTarget)})"
        val enterLine = buildString {
            append("chroot ")
            append(shellQuote(rootfs))
            append(" /usr/bin/env -i")
            append(" HOME=").append(shellQuote(config.guestHomePath))
            append(" USER=").append(shellQuote(config.username))
            append(" DISPLAY=").append(shellQuote(config.display))
            append(" XDG_RUNTIME_DIR=/tmp")
            append(" PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
            append(" TERM=xterm-256color ")
            append(guestCommand)
        }
        return (mountLines + shmLine + enterLine).joinToString(" && ")
    }

    /**
     * Generates a cleanup command that unmounts chroot bind mounts in reverse order.
     */
    fun buildChrootUmountCommand(config: ContainerConfig): String {
        val rootfs = config.rootfsPath.trimEnd('/')
        val shmTarget = "$rootfs/dev/shm"
        val targets = listOf(shmTarget) + config.resolvedMounts().reversed().map { "$rootfs${it.guestPath}" }
        return targets.joinToString("; ") { "umount -l ${shellQuote(it)} 2>/dev/null || true" }
    }

    /**
     * Generates the launch command for Antigravity Desktop (or other Electron-based Linux apps)
     * with the sandbox flags commonly required inside Android chroot/proot environments.
     */
    fun buildDesktopAppCommand(
        binaryPath: String,
        display: String = ":1",
        extraArgs: List<String> = emptyList(),
    ): String {
        val args = mutableListOf(
            "DISPLAY=${shellQuote(display)}",
            shellQuote(binaryPath),
            "--no-sandbox",
            "--disable-gpu-sandbox",
        )
        args.addAll(extraArgs.map(::shellQuote))
        return args.joinToString(" ")
    }

    internal fun shellQuote(value: String): String {
        return if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || it in "/._-:=" }) {
            value
        } else {
            "'" + value.replace("'", "'\"'\"'") + "'"
        }
    }
}
