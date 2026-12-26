package com.antigravity.android.core.apps

/**
 * Represents a Linux GUI or terminal application discovered from a `.desktop` entry.
 */
data class InstalledApp(
    val id: String,
    val name: String,
    val exec: String,
    val iconName: String? = null,
    val iconPath: String? = null,
    val isTerminal: Boolean = false,
    val categories: List<String> = emptyList(),
    val comment: String? = null,
    val sourcePath: String = "",
)
