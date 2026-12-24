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
    fun buildStartCommand(config: ContainerConfig, guestCommand: String = "/bin/bash -l"): String {
        config.validate().getOrThrow()
        return when (config.mode) {
            RuntimeMode.PROOT -> buildProotCommand(config, guestCommand)
            RuntimeMode.CHROOT -> buildChrootCommand(config, guestCommand)
        }
    }

    /**
     * Generates a PRoot command that requires no root privileges.
     */
    fun buildProotCommand(config: ContainerConfig, guestCommand: String = "/bin/bash -l"): String {
        val parts = mutableListOf(
            "proot",
            "--link2symlink",
            "-0",
            "-r", shellQuote(config.rootfsPath),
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
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "TERM=xterm-256color",
                guestCommand,
            )
        )
        return parts.joinToString(" ")
    }

    /**
     * Generates a rooted chroot command that bind-mounts the hybrid directories and enters the rootfs.
     */
    fun buildChrootCommand(config: ContainerConfig, guestCommand: String = "/bin/bash -l"): String {
        val rootfs = config.rootfsPath.trimEnd('/')
        val mountLines = config.resolvedMounts().map { mount ->
            val target = "$rootfs${mount.guestPath}"
            val flags = if (mount.readOnly) "--bind -o ro" else "--bind"
            "mkdir -p ${shellQuote(target)} && mount $flags ${shellQuote(mount.hostPath)} ${shellQuote(target)}"
        }
        val enterLine = buildString {
            append("chroot ")
            append(shellQuote(rootfs))
            append(" /usr/bin/env -i")
            append(" HOME=").append(shellQuote(config.guestHomePath))
            append(" USER=").append(shellQuote(config.username))
            append(" DISPLAY=").append(shellQuote(config.display))
            append(" PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
            append(" TERM=xterm-256color ")
            append(guestCommand)
        }
        return (mountLines + enterLine).joinToString(" && ")
    }

    /**
     * Generates the launch command for Antigravity Desktop (or other Electron-based Linux apps)
     * with the sandbox flags commonly required inside Android chroot/proot environments.
     */
    fun buildDesktopAppCommand(
        binaryPath: String,
        display: String = ":0",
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

    private fun shellQuote(value: String): String {
        return if (value.all { it.isLetterOrDigit() || it in "/._-:=" }) {
            value
        } else {
            "'" + value.replace("'", "'\"'\"'") + "'"
        }
    }
}
