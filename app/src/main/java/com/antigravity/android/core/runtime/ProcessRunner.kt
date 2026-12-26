package com.antigravity.android.core.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Output line emitted by a running shell command.
 */
sealed class ProcessOutput {
    data class Line(val text: String, val isError: Boolean = false) : ProcessOutput()
    data class Exited(val code: Int) : ProcessOutput()
    data class Failed(val error: String) : ProcessOutput()
}

/**
 * Executes shell commands (plain `sh` or rooted `su -c`) on [Dispatchers.IO]
 * and streams stdout/stderr lines as a cold [Flow].
 */
class ProcessRunner {

    /**
     * Runs [command] via `su -c` when [asRoot] is true, otherwise `sh -c`.
     */
    fun run(command: String, asRoot: Boolean = false): Flow<ProcessOutput> = flow {
        val shellCmd = if (asRoot) {
            listOf("su", "-c", command)
        } else {
            listOf("sh", "-c", command)
        }
        val process = try {
            ProcessBuilder(shellCmd)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            emit(ProcessOutput.Failed(e.message ?: "Failed to start process"))
            return@flow
        }

        try {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    emit(ProcessOutput.Line(line))
                }
            }
            val exitCode = process.waitFor()
            emit(ProcessOutput.Exited(exitCode))
        } catch (e: Exception) {
            emit(ProcessOutput.Failed(e.message ?: "Process execution failed"))
        } finally {
            process.destroy()
        }
    }.flowOn(Dispatchers.IO)
}
