package com.antigravity.android.core.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter

enum class TerminalSessionState(val label: String) {
    IDLE("IDLE"),
    RUNNING("LIVE"),
    EXITED("EXITED"),
    ERROR("ERROR"),
}

/**
 * Manages a persistent interactive shell process (`sh` or `su`) with live stdin/stdout streaming,
 * control character sending, and command history.
 */
class InteractiveTerminalSession(
    private val maxLines: Int = 600,
) {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var readerJob: Job? = null

    private val _state = MutableStateFlow(TerminalSessionState.IDLE)
    val state: StateFlow<TerminalSessionState> = _state.asStateFlow()

    private val _lines = MutableStateFlow<List<String>>(listOf("NEON//DECK interactive shell ready."))
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _rawLines = MutableStateFlow<List<String>>(listOf("\u001B[36;1mNEON//DECK\u001B[0m interactive shell ready."))
    val rawLines: StateFlow<List<String>> = _rawLines.asStateFlow()

    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    fun start(
        scope: CoroutineScope,
        asRoot: Boolean,
        initCommand: String? = null,
        workingDir: java.io.File? = null,
        extraEnv: Map<String, String> = emptyMap(),
    ) {
        stop()
        val cmd = if (asRoot) listOf("su") else listOf("sh")
        val proc = try {
            ProcessBuilder(cmd)
                .apply {
                    if (workingDir != null && workingDir.isDirectory) {
                        directory(workingDir)
                        environment()["HOME"] = workingDir.absolutePath
                    }
                    environment()["TERM"] = "xterm-256color"
                    environment().putAll(extraEnv)
                }
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            _state.value = TerminalSessionState.ERROR
            appendLine("[error: failed to start shell — ${e.message}]")
            return
        }

        process = proc
        writer = BufferedWriter(OutputStreamWriter(proc.outputStream))
        _state.value = TerminalSessionState.RUNNING
        appendLine("[session started: ${cmd.joinToString(" ")} | cwd=${workingDir?.absolutePath ?: "/"}]")

        readerJob = scope.launch(Dispatchers.IO) {
            try {
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        appendLine(line)
                    }
                }
                val code = proc.waitFor()
                _state.value = TerminalSessionState.EXITED
                appendLine("[session exited with code $code]")
            } catch (e: Exception) {
                if (isActive) {
                    _state.value = TerminalSessionState.ERROR
                    appendLine("[stream error: ${e.message}]")
                }
            }
        }

        if (!initCommand.isNullOrBlank()) {
            sendCommand(initCommand)
        }
    }

    fun sendCommand(command: String) {
        val trimmed = command.trimEnd()
        if (trimmed.isNotEmpty()) {
            _history.value = (_history.value + trimmed).takeLast(50)
        }
        appendLine("\u001B[36m$\u001B[0m $trimmed")
        writeRaw("$trimmed\n")
    }

    fun sendRaw(sequence: String) {
        writeRaw(sequence)
    }

    fun sendCtrlC() {
        appendLine("^C")
        writeRaw("\u0003")
    }

    fun sendCtrlD() {
        appendLine("^D")
        writeRaw("\u0004")
    }

    fun sendCtrlL() {
        clear()
        writeRaw("\u000C")
    }

    fun sendArrowUp() = writeRaw("\u001B[A")
    fun sendArrowDown() = writeRaw("\u001B[B")
    fun sendArrowRight() = writeRaw("\u001B[C")
    fun sendArrowLeft() = writeRaw("\u001B[D")
    fun sendHome() = writeRaw("\u001B[H")
    fun sendEnd() = writeRaw("\u001B[F")

    fun sendTab() {
        writeRaw("\t")
    }

    fun sendEscape() {
        writeRaw("\u001B")
    }

    fun clear() {
        _lines.value = listOf("[buffer cleared]")
        _rawLines.value = listOf("\u001B[2J\u001B[2m[buffer cleared]\u001B[0m")
    }

    fun stop() {
        readerJob?.cancel()
        readerJob = null
        runCatching { writer?.close() }
        runCatching { process?.destroy() }
        writer = null
        process = null
        if (_state.value == TerminalSessionState.RUNNING) {
            _state.value = TerminalSessionState.EXITED
        }
    }

    private fun writeRaw(data: String) {
        val w = writer ?: return
        runCatching {
            w.write(data)
            w.flush()
        }.onFailure { e ->
            _state.value = TerminalSessionState.ERROR
            appendLine("[write error: ${e.message}]")
        }
    }

    private fun appendLine(rawLine: String) {
        if (AnsiParser.isClearScreen(rawLine)) {
            _lines.value = emptyList()
            _rawLines.value = emptyList()
        }
        val cleaned = AnsiParser.applyCarriageReturn(AnsiParser.stripAnsi(rawLine))
        val current = _lines.value
        _lines.value = if (current.size >= maxLines) {
            current.drop(current.size - maxLines + 1) + cleaned
        } else {
            current + cleaned
        }
        val currentRaw = _rawLines.value
        _rawLines.value = if (currentRaw.size >= maxLines) {
            currentRaw.drop(currentRaw.size - maxLines + 1) + rawLine
        } else {
            currentRaw + rawLine
        }
    }
}
