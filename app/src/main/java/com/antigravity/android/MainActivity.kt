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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.antigravity.android.core.EnvironmentManager
import com.antigravity.android.core.RootChecker
import com.antigravity.android.core.RuntimeMode
import com.antigravity.android.core.apps.AppRegistry
import com.antigravity.android.core.apps.InstalledApp
import com.antigravity.android.core.runtime.InteractiveTerminalSession
import com.antigravity.android.core.runtime.ProcessOutput
import com.antigravity.android.core.runtime.ProcessRunner
import com.antigravity.android.core.runtime.ProotResolver
import com.antigravity.android.core.runtime.RootfsInstaller
import com.antigravity.android.core.vnc.RfbClient
import com.antigravity.android.core.vnc.RfbFramebuffer
import com.antigravity.android.core.vnc.VncConnectionState
import com.antigravity.android.core.vnc.VncServerManager
import com.antigravity.android.ui.EnvStats
import com.antigravity.android.ui.InstallPhase
import com.antigravity.android.ui.SetupScreen
import com.antigravity.android.ui.TerminalScreen
import com.antigravity.android.ui.VncCanvasScreen
import com.antigravity.android.ui.theme.NeonDeckTheme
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
    SETUP("Settings"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val envManager = EnvironmentManager(filesDir)
        setContent {
            NeonDeckTheme {
                NeonDeckApp(envManager = envManager)
            }
        }
    }
}

@Composable
private fun NeonDeckApp(envManager: EnvironmentManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val rootAvailable = remember { RootChecker.isRootAvailable() }
    val prootBinary = remember {
        ProotResolver.resolve(
            nativeLibraryDir = context.applicationInfo.nativeLibraryDir,
            filesDir = context.filesDir,
        )
    }
    val processRunner = remember { ProcessRunner() }
    val terminalSession = remember { InteractiveTerminalSession() }
    val rootfsInstaller = remember(envManager) { RootfsInstaller(envManager.rootfsDir) }
    val rfbClient = remember { RfbClient(host = "127.0.0.1", port = 5901) }

    val termState by terminalSession.state.collectAsState()
    val termLines by terminalSession.lines.collectAsState()
    val termHistory by terminalSession.history.collectAsState()

    var activeTab by remember { mutableStateOf(AppTab.APPS) }
    var selectedMode by remember { mutableStateOf(RootChecker.recommendedMode(rootAvailable)) }
    var selectedDistro by remember { mutableStateOf(DistroId.ALPINE) }
    var username by remember { mutableStateOf("user") }
    var sharedProjectsPath by remember { mutableStateOf("/storage/emulated/0/Projects") }
    var dnsInput by remember { mutableStateOf("1.1.1.1, 8.8.8.8") }
    var vncPortInput by remember { mutableStateOf("5901") }
    var vncResolution by remember { mutableStateOf("1280x720") }

    var statusMessage by remember { mutableStateOf("Ready. Auto-selected ${selectedMode.displayName}.") }
    var rootfsInstalled by remember { mutableStateOf(rootfsInstaller.isRootfsInstalled()) }
    var envStats by remember { mutableStateOf(EnvStats()) }
    var installPhase by remember { mutableStateOf(InstallPhase.IDLE) }
    var installProgress by remember { mutableStateOf<Float?>(null) }
    var installMessage by remember { mutableStateOf("") }

    var vncState by remember { mutableStateOf(VncConnectionState.STOPPED) }
    var vncFramebuffer by remember { mutableStateOf<RfbFramebuffer?>(null) }
    var vncJob by remember { mutableStateOf<Job?>(null) }

    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }

    val parsedDns = remember(dnsInput) {
        dnsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
    val parsedVncPort = remember(vncPortInput) {
        vncPortInput.toIntOrNull()?.takeIf { it in 1..65535 } ?: 5901
    }

    val config = remember(selectedMode, selectedDistro, username, sharedProjectsPath, parsedDns, parsedVncPort, vncResolution) {
        envManager.defaultConfig(
            mode = selectedMode,
            sharedProjectsHostPath = sharedProjectsPath.trim(),
        ).copy(
            distro = selectedDistro,
            username = username.trim().ifEmpty { "user" },
            dnsServers = parsedDns,
            vncPort = parsedVncPort,
            vncResolution = vncResolution,
        )
    }

    val appRegistry = remember(envManager) {
        AppRegistry(envManager.rootfsDir, envManager.privateHomeDir)
    }

    fun dirSizeMb(dir: File): Double {
        if (!dir.exists()) return 0.0
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return bytes / (1024.0 * 1024.0)
    }

    fun refreshStats() {
        scope.launch {
            val stats = withContext(Dispatchers.IO) {
                EnvStats(
                    rootfsSizeMb = dirSizeMb(envManager.rootfsDir),
                    homeSizeMb = dirSizeMb(envManager.privateHomeDir),
                    projectsExists = File(sharedProjectsPath.trim()).isDirectory,
                )
            }
            rootfsInstalled = rootfsInstaller.isRootfsInstalled()
            envStats = stats
        }
    }

    fun runOneOff(command: String, asRoot: Boolean = selectedMode == RuntimeMode.CHROOT) {
        scope.launch {
            processRunner.run(command, asRoot = asRoot).collect { event ->
                if (event is ProcessOutput.Failed) {
                    snackbarHostState.showSnackbar("Error: ${event.error}")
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

    fun buildLaunchCmd(guestCommand: String): String? {
        if (selectedMode == RuntimeMode.PROOT && prootBinary == null) {
            val msg = "PRoot binary not found. Switch to Chroot (Root) in Settings or bundle libproot.so."
            statusMessage = msg
            scope.launch { snackbarHostState.showSnackbar(msg) }
            return null
        }
        return CommandBuilder.buildStartCommand(
            config,
            guestCommand = guestCommand,
            prootBinary = prootBinary ?: "proot",
        )
    }

    fun startVncSession() {
        val startCmd = buildLaunchCmd(VncServerManager.buildStartSessionCommand(config)) ?: return
        vncJob?.cancel()
        vncState = VncConnectionState.STARTING
        runOneOff(startCmd)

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
        runOneOff(stopCmd)
    }

    LaunchedEffect(Unit) {
        rescanApps()
        refreshStats()
    }

    DisposableEffect(Unit) {
        onDispose {
            terminalSession.stop()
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
                        terminalSession.start(scope, asRoot = selectedMode == RuntimeMode.CHROOT, initCommand = cmd)
                        activeTab = AppTab.TERMINAL
                    } else {
                        val cmd = CommandBuilder.buildStartCommand(
                            config,
                            guestCommand = CommandBuilder.buildDesktopAppCommand(app.exec, display = config.display),
                        )
                        runOneOff(cmd)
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

            AppTab.TERMINAL -> TerminalScreen(
                state = termState,
                lines = termLines,
                history = termHistory,
                onStartSession = {
                    terminalSession.start(scope, asRoot = selectedMode == RuntimeMode.CHROOT)
                },
                onStopSession = { terminalSession.stop() },
                onSendCommand = { cmd -> terminalSession.sendCommand(cmd) },
                onCtrlC = { terminalSession.sendCtrlC() },
                onCtrlD = { terminalSession.sendCtrlD() },
                onTab = { terminalSession.sendTab() },
                onEscape = { terminalSession.sendEscape() },
                onClear = { terminalSession.clear() },
                onCopyAll = { copyToClipboard("Terminal log", termLines.joinToString("\n")) },
                modifier = Modifier.padding(padding),
            )

            AppTab.SETUP -> SetupScreen(
                rootAvailable = rootAvailable,
                rootfsInstalled = rootfsInstalled,
                envStats = envStats,
                installPhase = installPhase,
                installProgress = installProgress,
                installMessage = installMessage,
                selectedMode = selectedMode,
                onSelectMode = { selectedMode = it },
                selectedDistro = selectedDistro,
                onSelectDistro = { selectedDistro = it },
                username = username,
                onUsernameChange = { username = it },
                sharedProjectsPath = sharedProjectsPath,
                onSharedProjectsPathChange = { sharedProjectsPath = it },
                dnsInput = dnsInput,
                onDnsInputChange = { dnsInput = it },
                vncPortInput = vncPortInput,
                onVncPortInputChange = { vncPortInput = it },
                vncResolution = vncResolution,
                onVncResolutionChange = { vncResolution = it },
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
                        refreshStats()
                        snackbarHostState.showSnackbar(statusMessage)
                    }
                },
                onInstallRootfs = {
                    val url = rootfsInstaller.defaultDownloadUrl(
                        distro = selectedDistro,
                        arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "aarch64",
                    )
                    if (url == null) {
                        installPhase = InstallPhase.IDLE
                        installMessage = "Custom rootfs selected — extract your tarball into ${envManager.rootfsDir.absolutePath}."
                        scope.launch { snackbarHostState.showSnackbar(installMessage) }
                        return@SetupScreen
                    }
                    installPhase = InstallPhase.DOWNLOADING
                    installProgress = 0f
                    installMessage = "Starting download…"
                    scope.launch {
                        val archive = File(context.cacheDir, "${selectedDistro.name.lowercase()}-rootfs.tar.gz")
                        val dl = rootfsInstaller.downloadArchive(url, archive) { p ->
                            installMessage = p.message
                            installProgress = p.fraction
                        }
                        if (dl.isFailure) {
                            installPhase = InstallPhase.ERROR
                            installProgress = null
                            installMessage = "Download failed: ${dl.exceptionOrNull()?.message}"
                            snackbarHostState.showSnackbar(installMessage)
                            return@launch
                        }
                        installPhase = InstallPhase.EXTRACTING
                        installProgress = null
                        installMessage = "Extracting rootfs…"
                        val ext = rootfsInstaller.extractArchive(archive) { p ->
                            installMessage = p.message
                        }
                        if (ext.isSuccess) {
                            installPhase = InstallPhase.READY
                            installProgress = 1f
                            installMessage = "Installed ${selectedDistro.displayName} rootfs."
                        } else {
                            installPhase = InstallPhase.ERROR
                            installMessage = "Extract failed: ${ext.exceptionOrNull()?.message}"
                        }
                        refreshStats()
                        rescanApps()
                        snackbarHostState.showSnackbar(installMessage)
                    }
                },
                onWipeRootfs = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            envManager.rootfsDir.deleteRecursively()
                            envManager.rootfsDir.mkdirs()
                        }
                        installPhase = InstallPhase.IDLE
                        installProgress = null
                        installMessage = "Rootfs wiped."
                        refreshStats()
                        rescanApps()
                        snackbarHostState.showSnackbar("Rootfs wiped")
                    }
                },
                onUnmountChroot = {
                    val umountCmd = CommandBuilder.buildChrootUmountCommand(config)
                    runOneOff(umountCmd, asRoot = true)
                    scope.launch { snackbarHostState.showSnackbar("Sent chroot unmount command") }
                },
                onRefreshStats = { refreshStats() },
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
            Text("NEON//DECK", style = MaterialTheme.typography.headlineSmall)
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
