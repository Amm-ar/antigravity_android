package com.antigravity.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.antigravity.android.core.CommandBuilder
import com.antigravity.android.core.EnvironmentManager
import com.antigravity.android.core.RuntimeMode
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val envManager = EnvironmentManager(filesDir)
        setContent {
            MaterialTheme {
                AntigravityHomeScreen(envManager = envManager)
            }
        }
    }
}

@Composable
private fun AntigravityHomeScreen(envManager: EnvironmentManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedMode by remember { mutableStateOf(RuntimeMode.PROOT) }
    var sharedProjectsPath by remember { mutableStateOf("/storage/emulated/0/Projects") }
    var statusMessage by remember { mutableStateOf("Hybrid layout ready to prepare.") }

    val config = remember(selectedMode, sharedProjectsPath) {
        envManager.defaultConfig(
            mode = selectedMode,
            sharedProjectsHostPath = sharedProjectsPath.trim(),
        )
    }

    val previewCommand = remember(config) {
        runCatching { CommandBuilder.buildStartCommand(config) }
            .getOrElse { "Invalid configuration: ${it.message}" }
    }

    val desktopCommand = remember(config.display) {
        CommandBuilder.buildDesktopAppCommand("/usr/bin/antigravity", display = config.display)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Antigravity Android",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Run Antigravity Desktop and Linux apps using a hybrid home/projects layout.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RuntimeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        label = { Text(mode.displayName) },
                    )
                }
            }

            OutlinedTextField(
                value = sharedProjectsPath,
                onValueChange = { sharedProjectsPath = it },
                label = { Text("Android shared projects folder") },
                supportingText = { Text("Mounted at ${config.guestProjectsPath}") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Hybrid Storage Layout",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Home (ext4/f2fs): ${config.privateHomePath} → ${config.guestHomePath}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "Projects (shared): ${config.sharedProjectsHostPath} → ${config.guestProjectsPath}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "Status: $statusMessage",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Launch Command (${selectedMode.displayName})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = previewCommand,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Desktop App Command",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = desktopCommand,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val result = envManager.ensureLayout(config)
                        statusMessage = if (result.isSuccess) {
                            "Prepared rootfs, private home, and /etc/resolv.conf."
                        } else {
                            "Failed: ${result.exceptionOrNull()?.message}"
                        }
                        scope.launch { snackbarHostState.showSnackbar(statusMessage) }
                    }
                ) {
                    Text("Prepare Layout")
                }

                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("launch-command", previewCommand))
                        scope.launch { snackbarHostState.showSnackbar("Command copied to clipboard") }
                    }
                ) {
                    Text("Copy Command")
                }
            }
        }
    }
}
