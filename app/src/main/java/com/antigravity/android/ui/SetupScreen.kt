package com.antigravity.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.antigravity.android.core.CommandBuilder
import com.antigravity.android.core.ContainerConfig
import com.antigravity.android.core.DistroId
import com.antigravity.android.core.DistroProfile
import com.antigravity.android.core.RuntimeMode
import com.antigravity.android.core.vnc.VncServerManager

enum class InstallPhase(val label: String) {
    IDLE("IDLE"),
    DOWNLOADING("DOWNLOADING"),
    EXTRACTING("EXTRACTING"),
    READY("READY"),
    ERROR("ERROR"),
}

data class EnvStats(
    val rootfsSizeMb: Double = 0.0,
    val homeSizeMb: Double = 0.0,
    val projectsExists: Boolean = false,
)

private val RESOLUTION_PRESETS = listOf("1280x720", "1920x1080", "1024x768")

/**
 * Overhauled NeonDeck Settings & Environment Management screen with live download progress,
 * storage diagnostics, container config controls, and chroot/rootfs management actions.
 */
@Composable
fun SetupScreen(
    rootAvailable: Boolean,
    rootfsInstalled: Boolean,
    envStats: EnvStats,
    installPhase: InstallPhase,
    installProgress: Float?,
    installMessage: String,
    selectedMode: RuntimeMode,
    onSelectMode: (RuntimeMode) -> Unit,
    selectedDistro: DistroId,
    onSelectDistro: (DistroId) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    sharedProjectsPath: String,
    onSharedProjectsPathChange: (String) -> Unit,
    dnsInput: String,
    onDnsInputChange: (String) -> Unit,
    vncPortInput: String,
    onVncPortInputChange: (String) -> Unit,
    vncResolution: String,
    onVncResolutionChange: (String) -> Unit,
    config: ContainerConfig,
    statusMessage: String,
    onPrepareLayout: () -> Unit,
    onInstallRootfs: () -> Unit,
    onWipeRootfs: () -> Unit,
    onUnmountChroot: () -> Unit,
    onRefreshStats: () -> Unit,
    onCopyStartCommand: () -> Unit,
    onCopyVncInstallCommand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmWipe by remember { mutableStateOf(false) }

    val previewCommand = remember(config) {
        runCatching { CommandBuilder.buildStartCommand(config) }
            .getOrElse { "Invalid configuration: ${it.message}" }
    }

    val isBusy = installPhase == InstallPhase.DOWNLOADING || installPhase == InstallPhase.EXTRACTING

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("NEON//SETTINGS", style = MaterialTheme.typography.headlineSmall)

        // --- Download & Install Status Card ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Rootfs Status", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (rootfsInstalled) "INSTALLED" else installPhase.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            installPhase == InstallPhase.ERROR -> MaterialTheme.colorScheme.error
                            rootfsInstalled || installPhase == InstallPhase.READY -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                }

                if (isBusy) {
                    if (installProgress != null) {
                        LinearProgressIndicator(
                            progress = { installProgress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "${(installProgress * 100).toInt()}% • $installMessage",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = installMessage,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                } else {
                    Text(
                        text = installMessage.ifBlank { statusMessage },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onInstallRootfs,
                        enabled = !isBusy,
                    ) {
                        Text(if (rootfsInstalled) "Reinstall Rootfs" else "Download & Install")
                    }
                    OutlinedButton(onClick = onPrepareLayout, enabled = !isBusy) {
                        Text("Prepare Layout")
                    }
                }
            }
        }

        // --- Environment Management & Diagnostics ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Environment", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onRefreshStats) { Text("Refresh") }
                }
                Text(
                    text = "Root (su): ${if (rootAvailable) "DETECTED" else "NOT FOUND"}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = String.format("Rootfs Size: %.1f MB", envStats.rootfsSizeMb),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = String.format("Private Home: %.1f MB", envStats.homeSizeMb),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Projects Dir: ${if (envStats.projectsExists) "ACCESSIBLE" else "MISSING"}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onUnmountChroot) {
                        Text("Unmount Chroot")
                    }
                    OutlinedButton(
                        onClick = { confirmWipe = true },
                        enabled = rootfsInstalled && !isBusy,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Text("Wipe Rootfs")
                    }
                }
            }
        }

        // --- Distribution & Runtime ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Distribution", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DistroProfile.ALL.forEach { profile ->
                        FilterChip(
                            selected = selectedDistro == profile.id,
                            onClick = { onSelectDistro(profile.id) },
                            label = { Text(profile.id.displayName) },
                        )
                    }
                }
                Text("Runtime Mode", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuntimeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = { onSelectMode(mode) },
                            label = { Text(mode.displayName) },
                        )
                    }
                }
            }
        }

        // --- Container & VNC Config ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Container & VNC Config", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    label = { Text("Linux username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sharedProjectsPath,
                    onValueChange = onSharedProjectsPathChange,
                    label = { Text("Android shared projects folder") },
                    supportingText = { Text("Mounted at ${config.guestProjectsPath}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = dnsInput,
                    onValueChange = onDnsInputChange,
                    label = { Text("DNS servers (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vncPortInput,
                    onValueChange = onVncPortInputChange,
                    label = { Text("VNC port") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("VNC Resolution", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RESOLUTION_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = vncResolution == preset,
                            onClick = { onVncResolutionChange(preset) },
                            label = { Text(preset) },
                        )
                    }
                }
            }
        }

        // --- Command Previews ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Command Previews", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = previewCommand,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text("Openbox + VNC Install", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = VncServerManager.buildInstallCommand(config),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCopyStartCommand) { Text("Copy Start") }
                    OutlinedButton(onClick = onCopyVncInstallCommand) { Text("Copy Openbox/VNC") }
                }
            }
        }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Wipe Rootfs?") },
            text = { Text("This will delete all files inside the Linux rootfs directory. Your private home and projects folder will remain untouched.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmWipe = false
                        onWipeRootfs()
                    },
                ) {
                    Text("Wipe", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("Cancel") }
            },
        )
    }
}
