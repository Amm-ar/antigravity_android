package com.antigravity.android

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.antigravity.android.core.CommandBuilder
import com.antigravity.android.core.ConfigStore
import com.antigravity.android.core.ContainerConfig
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
import com.antigravity.android.core.runtime.TerminalSessionState
import com.antigravity.android.core.vnc.RfbClient
import com.antigravity.android.core.vnc.VncConnectionState
import com.antigravity.android.core.vnc.VncServerManager
import com.antigravity.android.ui.VncSurfaceView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var envManager: EnvironmentManager
    private lateinit var configStore: ConfigStore
    private lateinit var appRegistry: AppRegistry
    private lateinit var rootfsInstaller: RootfsInstaller
    private val processRunner = ProcessRunner()
    private val terminalSession = InteractiveTerminalSession()
    private val rfbClient = RfbClient(host = "127.0.0.1", port = 5901)

    private var rootAvailable = false
    private var prootBinary: String? = null
    private var selectedMode = RuntimeMode.PROOT
    private var selectedDistro = DistroId.ALPINE
    private var vncJob: Job? = null
    private var historyIndex = -1

    // Views
    private lateinit var topModeBadge: TextView
    private lateinit var screenApps: View
    private lateinit var screenDesktop: View
    private lateinit var screenTerminal: View
    private lateinit var screenSettings: View

    private lateinit var navIndicators: List<View>
    private lateinit var navLabels: List<TextView>

    private lateinit var appsEmptyCard: View
    private lateinit var appsGrid: GridLayout

    private lateinit var vncStatusText: TextView
    private lateinit var vncSurface: VncSurfaceView
    private lateinit var btnVncStart: Button
    private lateinit var btnVncStop: Button

    private lateinit var termStatusBadge: TextView
    private lateinit var termOutput: TextView
    private lateinit var termScroll: ScrollView
    private lateinit var termInput: EditText
    private lateinit var btnTermStart: Button
    private lateinit var btnTermStop: Button

    private lateinit var cfgInstallBadge: TextView
    private lateinit var cfgProgress: ProgressBar
    private lateinit var cfgInstallMsg: TextView
    private lateinit var cfgStatsText: TextView
    private lateinit var cfgUsername: EditText
    private lateinit var cfgProjects: EditText
    private lateinit var cfgDns: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        envManager = EnvironmentManager(filesDir)
        configStore = ConfigStore(this)
        appRegistry = AppRegistry(envManager.rootfsDir, envManager.privateHomeDir)
        rootfsInstaller = RootfsInstaller(envManager.rootfsDir)
        rootAvailable = RootChecker.isRootAvailable()
        prootBinary = ProotResolver.resolve(
            nativeLibraryDir = applicationInfo.nativeLibraryDir,
            filesDir = filesDir,
        )
        val saved = configStore.load(defaultMode = RuntimeMode.PROOT)
        selectedMode = saved.mode
        selectedDistro = saved.distro

        bindViews()
        cfgUsername.setText(saved.username)
        cfgProjects.setText(saved.sharedProjectsPath)
        cfgDns.setText(saved.dns)
        setupNavigation()
        setupAppsScreen()
        setupDesktopScreen()
        setupTerminalScreen()
        setupSettingsScreen()
        observeTerminal()

        updateTopBadge()
        rescanApps()
        refreshStats()
    }

    override fun onPause() {
        super.onPause()
        saveSettings()
    }

    private fun saveSettings() {
        configStore.save(
            ConfigStore.SavedSettings(
                distro = selectedDistro,
                mode = selectedMode,
                username = cfgUsername.text.toString().trim().ifEmpty { "user" },
                sharedProjectsPath = cfgProjects.text.toString().trim().ifEmpty { "/storage/emulated/0/Projects" },
                dns = cfgDns.text.toString().trim().ifEmpty { "1.1.1.1, 8.8.8.8" },
                vncPort = 5901,
                vncResolution = "1280x720",
            )
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        vncJob?.cancel()
        rfbClient.disconnect()
        terminalSession.stop()
        scope.cancel()
    }

    private fun bindViews() {
        topModeBadge = findViewById(R.id.top_mode_badge)
        screenApps = findViewById(R.id.screen_apps)
        screenDesktop = findViewById(R.id.screen_desktop)
        screenTerminal = findViewById(R.id.screen_terminal)
        screenSettings = findViewById(R.id.screen_settings)

        navIndicators = listOf(
            findViewById(R.id.ind_apps),
            findViewById(R.id.ind_desktop),
            findViewById(R.id.ind_terminal),
            findViewById(R.id.ind_settings),
        )
        navLabels = listOf(
            findViewById(R.id.lbl_apps),
            findViewById(R.id.lbl_desktop),
            findViewById(R.id.lbl_terminal),
            findViewById(R.id.lbl_settings),
        )

        appsEmptyCard = findViewById(R.id.apps_empty_card)
        appsGrid = findViewById(R.id.apps_grid)

        vncStatusText = findViewById(R.id.vnc_status_text)
        vncSurface = findViewById(R.id.vnc_surface)
        btnVncStart = findViewById(R.id.btn_vnc_start)
        btnVncStop = findViewById(R.id.btn_vnc_stop)

        termStatusBadge = findViewById(R.id.term_status_badge)
        termOutput = findViewById(R.id.term_output)
        termScroll = findViewById(R.id.term_scroll)
        termInput = findViewById(R.id.term_input)
        btnTermStart = findViewById(R.id.btn_term_start)
        btnTermStop = findViewById(R.id.btn_term_stop)

        cfgInstallBadge = findViewById(R.id.cfg_install_badge)
        cfgProgress = findViewById(R.id.cfg_progress)
        cfgInstallMsg = findViewById(R.id.cfg_install_msg)
        cfgStatsText = findViewById(R.id.cfg_stats_text)
        cfgUsername = findViewById(R.id.cfg_username)
        cfgProjects = findViewById(R.id.cfg_projects)
        cfgDns = findViewById(R.id.cfg_dns)
    }

    private fun setupNavigation() {
        val navIds = listOf(R.id.nav_apps, R.id.nav_desktop, R.id.nav_terminal, R.id.nav_settings)
        navIds.forEachIndexed { index, id ->
            findViewById<View>(id).setOnClickListener { switchTab(index) }
        }
        switchTab(0)
    }

    private fun switchTab(index: Int) {
        val screens = listOf(screenApps, screenDesktop, screenTerminal, screenSettings)
        val cyan = getColor(R.color.nd_cyan)
        val muted = getColor(R.color.nd_muted)
        screens.forEachIndexed { i, v ->
            v.visibility = if (i == index) View.VISIBLE else View.GONE
            navIndicators[i].setBackgroundColor(if (i == index) cyan else Color.TRANSPARENT)
            navLabels[i].setTextColor(if (i == index) cyan else muted)
        }
    }

    private fun updateTopBadge() {
        topModeBadge.text = if (selectedMode == RuntimeMode.CHROOT) "CHROOT" else "PROOT"
    }

    private fun currentConfig(): ContainerConfig {
        val dns = cfgDns.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return envManager.defaultConfig(
            mode = selectedMode,
            sharedProjectsHostPath = cfgProjects.text.toString().trim(),
        ).copy(
            distro = selectedDistro,
            username = cfgUsername.text.toString().trim().ifEmpty { "user" },
            dnsServers = dns,
        )
    }

    private fun buildLaunchCmd(guestCommand: String): String? {
        if (selectedMode == RuntimeMode.PROOT && prootBinary == null) {
            toast("PRoot binary not found. Bundle libproot.so in jniLibs/ or switch to Chroot (Root) in Config.")
            return null
        }
        val loaderFile = File(applicationInfo.nativeLibraryDir, "libproot-loader.so")
        return CommandBuilder.buildStartCommand(
            currentConfig(),
            guestCommand = guestCommand,
            prootBinary = prootBinary ?: "proot",
            prootTmpDir = cacheDir.absolutePath,
            prootLoaderPath = if (loaderFile.exists()) loaderFile.absolutePath else null,
        )
    }

    // --- Apps Screen ---
    private fun setupAppsScreen() {
        findViewById<Button>(R.id.btn_rescan).setOnClickListener { rescanApps() }
    }

    private fun rescanApps() {
        scope.launch {
            val apps = withContext(Dispatchers.IO) { appRegistry.scanInstalledApps() }
            renderApps(apps)
        }
    }

    private fun renderApps(apps: List<InstalledApp>) {
        appsGrid.removeAllViews()
        appsEmptyCard.visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
        for (app in apps) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card_neon)
                val pad = dp(12)
                setPadding(pad, pad, pad, pad)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener { launchApp(app) }
            }
            card.addView(TextView(this).apply {
                text = if (app.isTerminal) "CLI" else "GUI"
                setTextColor(getColor(if (app.isTerminal) R.color.nd_lime else R.color.nd_cyan))
                textSize = 10f
                typeface = Typeface.MONOSPACE
            })
            card.addView(TextView(this).apply {
                text = app.name
                setTextColor(getColor(R.color.nd_ice))
                textSize = 13f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                maxLines = 1
            })
            card.addView(TextView(this).apply {
                text = app.exec
                setTextColor(getColor(R.color.nd_muted))
                textSize = 10f
                typeface = Typeface.MONOSPACE
                maxLines = 1
            })
            appsGrid.addView(card)
        }
    }

    private fun launchApp(app: InstalledApp) {
        if (app.isTerminal) {
            val cmd = buildLaunchCmd(app.exec) ?: return
            terminalSession.start(scope, asRoot = selectedMode == RuntimeMode.CHROOT, initCommand = cmd)
            switchTab(2)
        } else {
            val cmd = buildLaunchCmd(CommandBuilder.buildDesktopAppCommand(app.exec, display = currentConfig().display)) ?: return
            runOneOff(cmd)
            switchTab(1)
        }
        toast("Launching ${app.name}")
    }

    // --- Desktop / VNC Screen ---
    private fun setupDesktopScreen() {
        vncSurface.onPointerTap = { x, y ->
            scope.launch {
                rfbClient.sendPointerEvent(x, y, buttonMask = 1)
                rfbClient.sendPointerEvent(x, y, buttonMask = 0)
            }
        }
        btnVncStart.setOnClickListener { startVncSession() }
        btnVncStop.setOnClickListener { stopVncSession() }
        findViewById<Button>(R.id.btn_vnc_external).setOnClickListener {
            val uri = Uri.parse(VncServerManager.buildVncUri(port = currentConfig().vncPort))
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                .onFailure { toast("No external VNC app found for $uri") }
        }
    }

    private fun setVncState(state: VncConnectionState) {
        vncStatusText.text = state.name
        val active = state == VncConnectionState.STARTING || state == VncConnectionState.CONNECTED
        btnVncStart.visibility = if (active) View.GONE else View.VISIBLE
        btnVncStop.visibility = if (active) View.VISIBLE else View.GONE
        vncStatusText.setTextColor(
            getColor(
                when (state) {
                    VncConnectionState.CONNECTED -> R.color.nd_lime
                    VncConnectionState.ERROR -> R.color.nd_crimson
                    else -> R.color.nd_magenta
                }
            )
        )
    }

    private fun startVncSession() {
        val startCmd = buildLaunchCmd(VncServerManager.buildStartSessionCommand(currentConfig())) ?: return
        vncJob?.cancel()
        setVncState(VncConnectionState.STARTING)
        runOneOff(startCmd)

        vncJob = scope.launch {
            delay(1500)
            val result = rfbClient.connect()
            if (result.isFailure) {
                setVncState(VncConnectionState.ERROR)
                toast("VNC connect failed: ${result.exceptionOrNull()?.message}")
                return@launch
            }
            setVncState(VncConnectionState.CONNECTED)
            vncSurface.updateFramebuffer(result.getOrNull())
            try {
                while (isActive && rfbClient.isConnected) {
                    val update = rfbClient.readNextFramebufferUpdate()
                    if (update != null) {
                        vncSurface.updateFramebuffer(update)
                    }
                    rfbClient.requestUpdate(incremental = true)
                }
            } catch (_: Exception) {
                if (isActive) setVncState(VncConnectionState.ERROR)
            }
        }
    }

    private fun stopVncSession() {
        vncJob?.cancel()
        vncJob = null
        rfbClient.disconnect()
        vncSurface.updateFramebuffer(null)
        setVncState(VncConnectionState.STOPPED)
        val stopCmd = buildLaunchCmd(VncServerManager.buildStopSessionCommand(currentConfig())) ?: return
        runOneOff(stopCmd)
    }

    private fun prootEnv(): Map<String, String> {
        val env = mutableMapOf("PROOT_TMP_DIR" to cacheDir.absolutePath)
        val loaderFile = File(applicationInfo.nativeLibraryDir, "libproot-loader.so")
        if (loaderFile.exists()) {
            env["PROOT_LOADER"] = loaderFile.absolutePath
        }
        return env
    }

    // --- Terminal Screen ---
    private fun setupTerminalScreen() {
        btnTermStart.setOnClickListener {
            envManager.ensureLayout(currentConfig())
            terminalSession.start(
                scope,
                asRoot = selectedMode == RuntimeMode.CHROOT,
                workingDir = filesDir,
                extraEnv = prootEnv(),
            )
        }
        btnTermStop.setOnClickListener { terminalSession.stop() }
        findViewById<Button>(R.id.btn_term_clear).setOnClickListener { terminalSession.clear() }
        findViewById<Button>(R.id.key_tab).setOnClickListener { terminalSession.sendTab() }
        findViewById<Button>(R.id.key_ctrl_c).setOnClickListener { terminalSession.sendCtrlC() }
        findViewById<Button>(R.id.key_ctrl_d).setOnClickListener { terminalSession.sendCtrlD() }
        findViewById<Button>(R.id.key_ctrl_l).setOnClickListener { terminalSession.sendCtrlL() }
        findViewById<Button>(R.id.key_esc).setOnClickListener { terminalSession.sendEscape() }
        findViewById<Button>(R.id.key_up).setOnClickListener {
            val h = terminalSession.history.value
            if (h.isNotEmpty()) {
                historyIndex = if (historyIndex == -1) h.lastIndex else (historyIndex - 1).coerceAtLeast(0)
                termInput.setText(h[historyIndex])
                termInput.setSelection(termInput.text.length)
            }
        }
        findViewById<Button>(R.id.key_down).setOnClickListener {
            val h = terminalSession.history.value
            if (h.isNotEmpty() && historyIndex != -1) {
                val next = historyIndex + 1
                if (next >= h.size) {
                    historyIndex = -1
                    termInput.setText("")
                } else {
                    historyIndex = next
                    termInput.setText(h[next])
                    termInput.setSelection(termInput.text.length)
                }
            }
        }
        findViewById<Button>(R.id.key_copy).setOnClickListener {
            copy("Terminal log", terminalSession.lines.value.joinToString("\n"))
        }

        val sendAction = {
            val text = termInput.text.toString()
            termInput.setText("")
            historyIndex = -1
            if (terminalSession.state.value != TerminalSessionState.RUNNING) {
                envManager.ensureLayout(currentConfig())
                terminalSession.start(
                    scope,
                    asRoot = selectedMode == RuntimeMode.CHROOT,
                    workingDir = filesDir,
                    extraEnv = prootEnv(),
                )
            }
            terminalSession.sendCommand(text)
        }
        findViewById<Button>(R.id.btn_term_send).setOnClickListener { sendAction() }
        termInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendAction()
                true
            } else {
                false
            }
        }
    }

    private fun observeTerminal() {
        scope.launch {
            terminalSession.state.collect { st ->
                termStatusBadge.text = st.label
                val running = st == TerminalSessionState.RUNNING
                btnTermStart.visibility = if (running) View.GONE else View.VISIBLE
                btnTermStop.visibility = if (running) View.VISIBLE else View.GONE
            }
        }
        scope.launch {
            terminalSession.lines.collect { lines ->
                termOutput.text = lines.joinToString("\n")
                termScroll.post { termScroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

    // --- Settings Screen ---
    private fun setupSettingsScreen() {
        val rbProot = findViewById<RadioButton>(R.id.rb_proot)
        val rbChroot = findViewById<RadioButton>(R.id.rb_chroot)
        if (selectedMode == RuntimeMode.CHROOT) rbChroot.isChecked = true else rbProot.isChecked = true

        findViewById<RadioGroup>(R.id.cfg_distro_group).setOnCheckedChangeListener { _, checkedId ->
            selectedDistro = when (checkedId) {
                R.id.rb_ubuntu -> DistroId.UBUNTU
                R.id.rb_custom -> DistroId.CUSTOM
                else -> DistroId.ALPINE
            }
        }
        findViewById<RadioGroup>(R.id.cfg_mode_group).setOnCheckedChangeListener { _, checkedId ->
            selectedMode = if (checkedId == R.id.rb_chroot) RuntimeMode.CHROOT else RuntimeMode.PROOT
            updateTopBadge()
        }

        findViewById<Button>(R.id.btn_cfg_prepare).setOnClickListener {
            scope.launch {
                val res = withContext(Dispatchers.IO) { envManager.ensureLayout(currentConfig()) }
                cfgInstallMsg.text = if (res.isSuccess) {
                    "Prepared rootfs, private home, and /etc/resolv.conf."
                } else {
                    "Failed: ${res.exceptionOrNull()?.message}"
                }
                refreshStats()
            }
        }

        findViewById<Button>(R.id.btn_cfg_install).setOnClickListener { installRootfs() }
        findViewById<Button>(R.id.btn_cfg_refresh).setOnClickListener { refreshStats() }
        findViewById<Button>(R.id.btn_cfg_umount).setOnClickListener {
            runOneOff(CommandBuilder.buildChrootUmountCommand(currentConfig()), asRoot = true)
            toast("Sent chroot unmount command")
        }
        findViewById<Button>(R.id.btn_cfg_wipe).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Wipe Rootfs?")
                .setMessage("This deletes all files in rootfs/. Your private home and projects stay safe.")
                .setPositiveButton("Wipe") { _, _ ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            envManager.rootfsDir.deleteRecursively()
                            envManager.rootfsDir.mkdirs()
                        }
                        cfgInstallMsg.text = "Rootfs wiped."
                        refreshStats()
                        rescanApps()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        findViewById<Button>(R.id.btn_copy_start).setOnClickListener {
            envManager.ensureLayout(currentConfig())
            val loaderFile = File(applicationInfo.nativeLibraryDir, "libproot-loader.so")
            val cmd = runCatching {
                CommandBuilder.buildStartCommand(
                    currentConfig(),
                    prootBinary = prootBinary ?: "proot",
                    prootTmpDir = cacheDir.absolutePath,
                    prootLoaderPath = if (loaderFile.exists()) loaderFile.absolutePath else null,
                )
            }.getOrElse { "Invalid config: ${it.message}" }
            copy("Start command", cmd)
        }
        findViewById<Button>(R.id.btn_copy_vnc).setOnClickListener {
            copy("Openbox/VNC install", VncServerManager.buildInstallCommand(currentConfig()))
        }
    }

    private fun installRootfs() {
        val url = rootfsInstaller.defaultDownloadUrl(
            distro = selectedDistro,
            arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "aarch64",
        )
        if (url == null) {
            cfgInstallMsg.text = "Custom rootfs: extract your tarball into ${envManager.rootfsDir.absolutePath}."
            return
        }
        cfgInstallBadge.text = "DOWNLOADING"
        cfgProgress.visibility = View.VISIBLE
        cfgProgress.isIndeterminate = false
        cfgProgress.progress = 0
        scope.launch {
            val archive = File(cacheDir, "${selectedDistro.name.lowercase()}-rootfs.tar.gz")
            val dl = rootfsInstaller.downloadArchive(url, archive) { p ->
                cfgInstallMsg.text = p.message
                if (p.fraction != null) {
                    cfgProgress.isIndeterminate = false
                    cfgProgress.progress = (p.fraction * 100).toInt()
                } else {
                    cfgProgress.isIndeterminate = true
                }
            }
            if (dl.isFailure) {
                cfgInstallBadge.text = "ERROR"
                cfgProgress.visibility = View.GONE
                cfgInstallMsg.text = "Download failed: ${dl.exceptionOrNull()?.message}"
                return@launch
            }
            cfgInstallBadge.text = "EXTRACTING"
            cfgProgress.isIndeterminate = true
            val ext = rootfsInstaller.extractArchive(archive) { p -> cfgInstallMsg.text = p.message }
            cfgProgress.visibility = View.GONE
            cfgInstallBadge.text = if (ext.isSuccess) "READY" else "ERROR"
            cfgInstallMsg.text = if (ext.isSuccess) {
                "Installed ${selectedDistro.displayName} rootfs."
            } else {
                "Extract failed: ${ext.exceptionOrNull()?.message}"
            }
            refreshStats()
            rescanApps()
        }
    }

    private fun refreshStats() {
        scope.launch {
            val rootfsMb = withContext(Dispatchers.IO) { dirSizeMb(envManager.rootfsDir) }
            val homeMb = withContext(Dispatchers.IO) { dirSizeMb(envManager.privateHomeDir) }
            val installed = rootfsInstaller.isRootfsInstalled()
            val projectsOk = File(cfgProjects.text.toString().trim()).isDirectory
            cfgInstallBadge.text = if (installed) "INSTALLED" else "MISSING"
            cfgStatsText.text = buildString {
                appendLine("Root (su): ${if (rootAvailable) "DETECTED" else "NOT FOUND"}")
                appendLine("PRoot: ${prootBinary ?: "NOT FOUND (use Chroot or bundle libproot.so)"}")
                appendLine(String.format("Rootfs Size: %.1f MB", rootfsMb))
                appendLine(String.format("Private Home: %.1f MB", homeMb))
                append("Projects Dir: ${if (projectsOk) "ACCESSIBLE" else "MISSING"}")
            }
        }
    }

    private fun dirSizeMb(dir: File): Double {
        if (!dir.exists()) return 0.0
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } / (1024.0 * 1024.0)
    }

    private fun runOneOff(command: String, asRoot: Boolean = selectedMode == RuntimeMode.CHROOT) {
        scope.launch {
            processRunner.run(command, asRoot = asRoot).collect { event ->
                if (event is ProcessOutput.Failed) toast("Error: ${event.error}")
            }
        }
    }

    private fun copy(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast("$label copied")
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
