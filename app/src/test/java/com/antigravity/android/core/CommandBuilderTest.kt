package com.antigravity.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CommandBuilderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleConfig(mode: RuntimeMode = RuntimeMode.PROOT): ContainerConfig {
        return ContainerConfig(
            rootfsPath = "/data/user/0/com.antigravity.android/files/rootfs",
            privateHomePath = "/data/user/0/com.antigravity.android/files/home",
            sharedProjectsHostPath = "/storage/emulated/0/Projects",
            username = "user",
            display = ":0",
            mode = mode,
        )
    }

    @Test
    fun `resolvedMounts configures hybrid home and projects layout`() {
        val mounts = sampleConfig().resolvedMounts()
        assertTrue(mounts.any { it.guestPath == "/home/user" && it.hostPath.endsWith("/files/home") })
        assertTrue(mounts.any { it.guestPath == "/home/user/projects" && it.hostPath == "/storage/emulated/0/Projects" })
        assertTrue(mounts.any { it.guestPath == "/dev" })
        assertTrue(mounts.any { it.guestPath == "/proc" })
        assertTrue(mounts.any { it.guestPath == "/sys" })
    }

    @Test
    fun `proot command includes link2symlink rootfs and hybrid bind mounts`() {
        val cmd = CommandBuilder.buildStartCommand(sampleConfig(RuntimeMode.PROOT))
        assertTrue(cmd.startsWith("proot --link2symlink -0 -r "))
        assertTrue(cmd.contains("-b /data/user/0/com.antigravity.android/files/home:/home/user"))
        assertTrue(cmd.contains("-b /storage/emulated/0/Projects:/home/user/projects"))
        assertTrue(cmd.contains("HOME=/home/user"))
        assertTrue(cmd.contains("DISPLAY=:0"))
    }

    @Test
    fun `chroot command creates mount targets and enters rootfs`() {
        val cmd = CommandBuilder.buildStartCommand(sampleConfig(RuntimeMode.CHROOT))
        assertTrue(cmd.contains("mount --bind /data/user/0/com.antigravity.android/files/home /data/user/0/com.antigravity.android/files/rootfs/home/user"))
        assertTrue(cmd.contains("mount --bind /storage/emulated/0/Projects /data/user/0/com.antigravity.android/files/rootfs/home/user/projects"))
        assertTrue(cmd.contains("chroot /data/user/0/com.antigravity.android/files/rootfs /usr/bin/env -i"))
    }

    @Test
    fun `validation rejects mounting shared storage directly as home`() {
        val unsafeConfig = sampleConfig().copy(
            extraMounts = listOf(BindMount("/storage/emulated/0/Home", "/home/user"))
        )
        val result = unsafeConfig.validate()
        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull()?.message?.contains("Refusing to mount shared storage") == true)
    }

    @Test
    fun `buildResolvConf falls back to default DNS servers when empty`() {
        val content = CommandBuilder.buildResolvConf(emptyList())
        assertEquals("nameserver 1.1.1.1\nnameserver 8.8.8.8\n", content)
    }

    @Test
    fun `buildDesktopAppCommand adds required sandbox flags`() {
        val cmd = CommandBuilder.buildDesktopAppCommand("/usr/bin/antigravity", display = ":1")
        assertEquals("DISPLAY=:1 /usr/bin/antigravity --no-sandbox --disable-gpu-sandbox", cmd)
    }

    @Test
    fun `environment manager creates hybrid directory layout and resolv conf`() {
        val manager = EnvironmentManager(tempFolder.root)
        val config = manager.defaultConfig()
        val result = manager.ensureLayout(config)
        assertTrue(result.isSuccess)
        assertTrue(manager.rootfsDir.isDirectory)
        assertTrue(manager.privateHomeDir.isDirectory)
        assertTrue(manager.resolvConfFile.isFile)
        assertTrue(manager.resolvConfFile.readText().contains("nameserver 1.1.1.1"))
    }
}
