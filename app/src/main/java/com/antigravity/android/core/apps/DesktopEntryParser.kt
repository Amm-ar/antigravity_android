package com.antigravity.android.core.apps

/**
 * Parses Freedesktop `.desktop` entry files into [InstalledApp] instances.
 */
object DesktopEntryParser {

    private val FIELD_CODE_REGEX = Regex("\\s%[fFuUdDnNickvm]")

    /**
     * Parses the text content of a `.desktop` file.
     * Returns `null` if the entry is hidden, marked `NoDisplay=true`, not an `Application`,
     * or missing required `Name`/`Exec` fields.
     */
    fun parse(content: String, id: String, sourcePath: String = ""): InstalledApp? {
        var inDesktopEntry = false
        val fields = mutableMapOf<String, String>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                inDesktopEntry = line == "[Desktop Entry]"
                continue
            }
            if (!inDesktopEntry) continue
            val eqIndex = line.indexOf('=')
            if (eqIndex <= 0) continue
            val key = line.substring(0, eqIndex).trim()
            val value = line.substring(eqIndex + 1).trim()
            // Prefer exact unlocalized keys
            if (!fields.containsKey(key)) {
                fields[key] = value
            }
        }

        val type = fields["Type"]
        if (type != null && type != "Application") return null
        if (fields["NoDisplay"].equals("true", ignoreCase = true)) return null
        if (fields["Hidden"].equals("true", ignoreCase = true)) return null

        val name = fields["Name"]?.takeIf { it.isNotBlank() } ?: return null
        val rawExec = fields["Exec"]?.takeIf { it.isNotBlank() } ?: return null
        val exec = stripFieldCodes(rawExec)
        if (exec.isBlank()) return null

        val categories = fields["Categories"]
            ?.split(';')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        return InstalledApp(
            id = id,
            name = name,
            exec = exec,
            iconName = fields["Icon"]?.takeIf { it.isNotBlank() },
            isTerminal = fields["Terminal"].equals("true", ignoreCase = true),
            categories = categories,
            comment = fields["Comment"]?.takeIf { it.isNotBlank() },
            sourcePath = sourcePath,
        )
    }

    internal fun stripFieldCodes(exec: String): String {
        return exec.replace(FIELD_CODE_REGEX, "").trim()
    }
}
