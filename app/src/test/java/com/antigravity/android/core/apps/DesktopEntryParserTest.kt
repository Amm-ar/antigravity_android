package com.antigravity.android.core.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopEntryParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parse extracts GUI desktop entry and strips field codes`() {
        val content = """
            [Desktop Entry]
            Type=Application
            Name=Antigravity IDE
            Exec=/usr/bin/antigravity %F
            Icon=antigravity
            Terminal=false
            Categories=Development;IDE;
        """.trimIndent()

        val app = DesktopEntryParser.parse(content, id = "antigravity")
        assertNotNull(app)
        assertEquals("Antigravity IDE", app!!.name)
        assertEquals("/usr/bin/antigravity", app.exec)
        assertEquals("antigravity", app.iconName)
        assertEquals(false, app.isTerminal)
        assertEquals(listOf("Development", "IDE"), app.categories)
    }

    @Test
    fun `parse skips NoDisplay and Hidden entries`() {
        val hidden = """
            [Desktop Entry]
            Type=Application
            Name=Hidden App
            Exec=/bin/true
            NoDisplay=true
        """.trimIndent()
        assertNull(DesktopEntryParser.parse(hidden, id = "hidden"))
    }

    @Test
    fun `app registry scans desktop files and resolves icons`() {
        val rootfs = tempFolder.newFolder("rootfs")
        val home = tempFolder.newFolder("home")
        val appsDir = File(rootfs, "usr/share/applications").apply { mkdirs() }
        val pixmapsDir = File(rootfs, "usr/share/pixmaps").apply { mkdirs() }
        File(pixmapsDir, "xterm.png").writeText("fake-png")
        File(appsDir, "xterm.desktop").writeText(
            """
            [Desktop Entry]
            Type=Application
            Name=XTerm
            Exec=xterm
            Icon=xterm
            Terminal=true
            """.trimIndent()
        )

        val apps = AppRegistry(rootfs, home).scanInstalledApps()
        assertEquals(1, apps.size)
        assertEquals("XTerm", apps[0].name)
        assertTrue(apps[0].isTerminal)
        assertNotNull(apps[0].iconPath)
    }
}
