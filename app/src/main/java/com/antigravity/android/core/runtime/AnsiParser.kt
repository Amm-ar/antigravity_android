package com.antigravity.android.core.runtime

/**
 * Lightweight ANSI/VT100 escape sequence stripper and line processor for terminal output.
 * Handles basic SGR color codes, screen clear (`ESC[2J`), and carriage-return line overwrites.
 */
object AnsiParser {

    private val ANSI_REGEX = Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private val CLEAR_SCREEN_REGEX = Regex("\\u001B\\[2J")

    /**
     * Removes ANSI escape sequences so text renders cleanly without raw `[32m` garbage.
     */
    fun stripAnsi(input: String): String {
        return input.replace(ANSI_REGEX, "")
    }

    /**
     * Returns true if the raw chunk requests a full screen clear (`ESC[2J`).
     */
    fun isClearScreen(raw: String): Boolean {
        return CLEAR_SCREEN_REGEX.containsMatchIn(raw)
    }

    /**
     * Applies carriage return (`\r`) semantics to a single line so progress bars
     * overwrite in place instead of spamming duplicate text.
     */
    fun applyCarriageReturn(line: String): String {
        val lastCr = line.lastIndexOf('\r')
        return if (lastCr >= 0 && lastCr < line.lastIndex) {
            line.substring(lastCr + 1)
        } else {
            line.replace("\r", "")
        }
    }
}
