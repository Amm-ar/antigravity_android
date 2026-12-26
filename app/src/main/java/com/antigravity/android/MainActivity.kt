package com.antigravity.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.android.core.CommandBuilder
import com.antigravity.android.core.DistroId
import com.antigravity.android.core.DistroProfile
import com.antigravity.android.core.EnvironmentManager
import com.antigravity.android.core.RootChecker
import com.antigravity.android.core.RuntimeMode
import com.antigravity.android.core.apps.AppRegistry
import com.antigravity.android.core.apps.InstalledApp
import com.antigravity.android.core.runtime.ProcessOutput
import com.antigravity.android.core.runtime.ProcessRunner
import com.antigravity.android.core.runtime.RootfsInstaller
import com.antigravity.android.core.vnc.RfbClient
import com.antigravity.android.core.vnc.RfbFramebuffer
import com.antigravity.android.core.vnc.VncConnectionState
import com.antigravity.android.core.vnc.VncServerManager
import com.antigravity.android.ui.VncCanvasScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class AppTab(val label: String) {
    APPS("Apps"),
    DESKTOP("Desktop"),
    TERMINAL("Terminal"),
    SETUP("Setup"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val envManager = EnvironmentManager(filesDir)
        setContent {
            MaterialTheme {
                AntigravityApp(envManager = envManager)
            }
        }
    }
}

@Composable
private fun AntigravityApp(envManager: EnvironmentManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val rootAvailable = remember { RootChecker.isRootAvailable() }
    val processRunner = remember { ProcessRunner() }
    val rootfsInstaller = remember(envManager) { RootfsInstaller(envManager.rootfsDir) }
    val rfbClient = remember { RfbClient(host = "127.0.0.1", port = 5901) }

    var activeTab by remember { mutableStateOf(AppTab.APPS) }
    var selectedMode by remember { mutableStateOf(RootChecker.recommendedMode(rootAvailable)) }
    var selectedDistro by remember { mutableStateOf(DistroId.ALPINE) }
    var sharedProjectsPath by remember { mutableStateOf("/storage/emulated/0/Projects") }
    var statusMessage by remember { mutableStateOf("Ready. Auto-selected ${selectedMode.displayName}.") }
    var rootfsInstalled by remember { mutableStateOf(rootfsInstaller.isRootfsInstalled()) }
    var isInstallingRootfs by remember { mutableStateOf(false) }

    var vncState by remember { mutableStateOf(VncConnectionState.STOPPED) }
    var vncFramebuffer by remember { mutableStateOf<RfbFramebuffer?>(null) }
    var vncJob by remember { mutableStateOf<Job?>(null) }

    var terminalLog by remember { mutableStateOf("Antigravity Android shell log ready.\n") }
    var terminalInput by remember { mutableStateOf("") }
    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }

    val config = remember(selectedMode, selectedDistro, sharedProjectsPath) {
        envManager.defaultConfig(
            mode = selectedMode,
            sharedProjectsHostPath = sharedProjectsPath.trim(),
        ).copy(distro = selectedDistro)
    }

    val appRegistry = remember(envManager) {
        AppRegistry(envManager.rootfsDir, envManager.privateHomeDir)
    }

    fun executeInShell(command: String, asRoot: Boolean = selectedMode == RuntimeMode.CHROOT) {
        terminalLog += "\n$ $command\n"
        scope.launch {
            processRunner.run(command, asRoot = asRoot).collect { event ->
                when (event) {
                    is ProcessOutput.Line -> terminalLog += "${event.text}\n"
                    is ProcessOutput.Exited -> terminalLog += "[exited ${event.code}]\n"
                    is ProcessOutput.Failed -> terminalLog += "[error: ${event.error}]\n"
                }
            }
        }
    }

    fun rescanApps() {
        scope.launch {
            val scanned = withContext(Dispatchers.IO) { appRegistry.scanInstalledApps() }
            installedApps = scanned
            statusMessage = if (scanned.isEmpty()) {
                "No .desktop apps found yet. Install apps inside the container and tap Rescan."
            } else {
                "Found ${scanned.size} installed app(s)."
            }
        }
    }

    fun startVncSession() {
        vncJob?.cancel()
        val startCmd = CommandBuilder.buildStartCommand(
            config,
            guestCommand = VncServerManager.buildStartSessionCommand(config),
        )
        vncState = VncConnectionState.STARTING
        executeInShell(startCmd)

        vncJob = scope.launch {
            delay(1500)
            val result = rfbClient.connect()
            if (result.isFailure) {
                vncState = VncConnectionState.ERROR
                statusMessage = "VNC connect failed: ${result.exceptionOrNull()?.message}"
                snackbarHostState.showSnackbar(statusMessage)
                return@launch
            }
            vncState = VncConnectionState.CONNECTED
            vncFramebuffer = result.getOrNull()
            try {
                while (isActive && rfbClient.isConnected) {
                    val update = rfbClient.readNextFramebufferUpdate()
                    if (update != null) {
                        vncFramebuffer = update
                    }
                    rfbClient.requestUpdate(incremental = true)
                }
            } catch (e: Exception) {
                if (isActive) {
                    vncState = VncConnectionState.ERROR
                    terminalLog += "[VNC disconnected: ${e.message}]\n"
                }
            }
        }
    }

    fun stopVncSession() {
        vncJob?.cancel()
        vncJob = null
        rfbClient.disconnect()
        vncFramebuffer = null
        vncState = VncConnectionState.STOPPED
        val stopCmd = CommandBuilder.buildStartCommand(
            config,
            guestCommand = VncServerManager.buildStopSessionCommand(config),
        )
        executeInShell(stopCmd)
    }

    LaunchedEffect(Unit) {
        rescanApps()
    }

    DisposableEffect(Unit) {
        onDispose {
            vncJob?.cancel()
            rfbClient.disconnect()
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch { snackbarHostState.showSnackbar("$label copied to clipboard") }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        icon = { Text(tab.label.take(1)) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        when (activeTab) {
            AppTab.APPS -> AppsTab(
                apps = installedApps,
                onRescan = { rescanApps() },
                onLaunchApp = { app ->
                    if (app.isTerminal) {
                        val cmd = CommandBuilder.buildStartCommand(config, guestCommand = app.exec)
                        executeInShell(cmd)
                        activeTab = AppTab.TERMINAL
                    } else {
                        val cmd = CommandBuilder.buildStartCommand(
                            config,
                            guestCommand = CommandBuilder.buildDesktopAppCommand(app.exec, display = config.display),
                        )
                        executeInShell(cmd)
                        activeTab = AppTab.DESKTOP
                    }
                    scope.launch { snackbarHostState.showSnackbar("Launching ${app.name}") }
                },
                modifier = Modifier.padding(padding),
            )

            AppTab.DESKTOP -> VncCanvasScreen(
                state = vncState,
                vncHost = "127.0.0.1",
                vncPort = config.vncPort,
                resolution = config.vncResolution,
                framebuffer = vncFramebuffer,
                onPointerTap = { x, y ->
                    scope.launch {
                        rfbClient.sendPointerEvent(x, y, buttonMask = 1)
                        rfbClient.sendPointerEvent(x, y, buttonMask = 0)
                    }
                },
                onStartDesktop = { startVncSession() },
                onStopDesktop = { stopVncSession() },
                onOpenExternalVnc = {
                    val uri = Uri.parse(VncServerManager.buildVncUri(port = config.vncPort))
                    val intent = Intent(Intent.ACTION_VIEW, uri)
                    runCatching { context.startActivity(intent) }
                        .onFailure {
                            scope.launch { snackbarHostState.showSnackbar("No external VNC app found for $uri") }
                        }
                },
                modifier = Modifier.padding(padding),
            )

            AppTab.TERMINAL -> TerminalTab(
                log = terminalLog,
                commandInput = terminalInput,
                onCommandInputChange = { terminalInput = it },
                onRunCommand = {
                    val trimmed = terminalInput.trim()
                    if (trimmed.isNotEmpty()) {
                        val wrapped = CommandBuilder.buildStartCommand(config, guestCommand = trimmed)
                        executeInShell(wrapped)
                        terminalInput = ""
                    }
                },
                onCopyLog = { copyToClipboard("Terminal log", terminalLog) },
                modifier = Modifier.padding(padding),
            )

            AppTab.SETUP -> SetupTab(
                rootAvailable = rootAvailable,
                rootfsInstalled = rootfsInstalled,
                isInstallingRootfs = isInstallingRootfs,
                selectedMode = selectedMode,
                onSelectMode = { selectedMode = it },
                selectedDistro = selectedDistro,
                onSelectDistro = { selectedDistro = it },
                sharedProjectsPath = sharedProjectsPath,
                onSharedProjectsPathChange = { sharedProjectsPath = it },
                config = config,
                statusMessage = statusMessage,
                onPrepareLayout = {
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { envManager.ensureLayout(config) }
                        statusMessage = if (result.isSuccess) {
                            "Prepared rootfs, private home, and /etc/resolv.conf."
                        } else {
                            "Failed: ${result.exceptionOrNull()?.message}"
                        }
                        snackbarHostState.showSnackbar(statusMessage)
                    }
                },
                onDownloadAndInstallRootfs = {
                    val url = rootfsInstaller.defaultDownloadUrl(
                        distro = selectedDistro,
                        arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "aarch64",
                    )
                    if (url == null) {
                        statusMessage = "Custom rootfs selected — extract your own tarball into ${envManager.rootfsDir.absolutePath}."
                        scope.launch { snackbarHostState.showSnackbar(statusMessage) }
                        return@SetupTab
                    }
                    isInstallingRootfs = true
                    scope.launch {
                        val archive = File(context.cacheDir, "${selectedDistro.name.lowercase()}-rootfs.tar.gz")
                        val dl = rootfsInstaller.downloadArchive(url, archive) { p ->
                            statusMessage = p.message
                        }
                        if (dl.isFailure) {
                            statusMessage = "Download failed: ${dl.exceptionOrNull()?.message}"
                            isInstallingRootfs = false
                            snackbarHostState.showSnackbar(statusMessage)
                            return@launch
                        }
                        val ext = rootfsInstaller.extractArchive(archive) { p ->
                            statusMessage = p.message
                        }
                        rootfsInstalled = rootfsInstaller.isRootfsInstalled()
                        isInstallingRootfs = false
                        statusMessage = if (ext.isSuccess) {
                            "Installed ${selectedDistro.displayName} rootfs."
                        } else {
                            "Extract failed: ${ext.exceptionOrNull()?.message}"
                        }
                        snackbarHostState.showSnackbar(statusMessage)
                        rescanApps()
                    }
                },
                onCopyStartCommand = {
                    val cmd = runCatching { CommandBuilder.buildStartCommand(config) }
                        .getOrElse { "Invalid configuration: ${it.message}" }
                    copyToClipboard("Start command", cmd)
                },
                onCopyVncInstallCommand = {
                    copyToClipboard("Openbox/VNC install", VncServerManager.buildInstallCommand(config))
                },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun AppsTab(
    apps: List<InstalledApp>,
    onRescan: () -> Unit,
    onLaunchApp: (InstalledApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Installed Apps", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = onRescan) {
                Text("Rescan")
            }
        }
        if (apps.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("No apps discovered yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When you install GUI or CLI apps inside the Linux rootfs, their .desktop entries will appear here automatically after rescan.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 128.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(apps, key = { it.id }) { app ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLaunchApp(app) },
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (app.isTerminal) "CLI" else "GUI",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = app.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.exec,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalTab(
    log: String,
    commandInput: String,
    onCommandInputChange: (String) -> Unit,
    onRunCommand: () -> Unit,
    onCopyLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Terminal", style = MaterialTheme.typography.headlineSmall)
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Text(
                text = log,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }
        OutlinedTextField(
            value = commandInput,
            onValueChange = onCommandInputChange,
            label = { Text("Command to run inside container") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRunCommand) { Text("Run") }
            OutlinedButton(onClick = onCopyLog) { Text("Copy Log") }
        }
    }
}

@Composable
private fun SetupTab(
    rootAvailable: Boolean,
    rootfsInstalled: Boolean,
    isInstallingRootfs: Boolean,
    selectedMode: RuntimeMode,
    onSelectMode: (RuntimeMode) -> Unit,
    selectedDistro: DistroId,
    onSelectDistro: (DistroId) -> Unit,
    sharedProjectsPath: String,
    onSharedProjectsPathChange: (String) -> Unit,
    config: com.antigravity.android.core.ContainerConfig,
    statusMessage: String,
    onPrepareLayout: () -> Unit,
    onDownloadAndInstallRootfs: () -> Unit,
    onCopyStartCommand: () -> Unit,
    onCopyVncInstallCommand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewCommand = remember(config) {
        runCatching { CommandBuilder.buildStartCommand(config) }
            .getOrElse { "Invalid configuration: ${it.message}" }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Setup", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = (if (rootAvailable) "Root detected — Chroot auto-selected." else "No root detected — using PRoot.") +
                if (rootfsInstalled) " • Rootfs installed" else " • Rootfs not installed",
            style = MaterialTheme.typography.bodySmall,
        )

        Text("Distribution", style = MaterialTheme.typography.titleSmall)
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

        OutlinedTextField(
            value = sharedProjectsPath,
            onValueChange = onSharedProjectsPathChange,
            label = { Text("Android shared projects folder") },
            supportingText = { Text("Mounted at ${config.guestProjectsPath}") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Hybrid Storage Layout", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Home: ${config.privateHomePath} → ${config.guestHomePath}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Projects: ${config.sharedProjectsHostPath} → ${config.guestProjectsPath}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(text = "Status: $statusMessage", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Start Command", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = previewCommand,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text("Openbox + VNC Setup", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = VncServerManager.buildInstallCommand(config),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPrepareLayout) { Text("Prepare Layout") }
            Button(
                onClick = onDownloadAndInstallRootfs,
                enabled = !isInstallingRootfs,
            ) {
                Text(if (isInstallingRootfs) "Installing…" else "Install Rootfs")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCopyStartCommand) { Text("Copy Start") }
            OutlinedButton(onClick = onCopyVncInstallCommand) { Text("Copy Openbox/VNC") }
        }
    }
}
