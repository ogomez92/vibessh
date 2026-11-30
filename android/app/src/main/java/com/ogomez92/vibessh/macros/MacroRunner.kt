package com.ogomez92.vibessh.macros

import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.MacroRun
import com.ogomez92.vibessh.data.model.MacroRunStatus
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.newId
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.data.store.SecureListStore
import com.ogomez92.vibessh.ssh.CredentialCache
import com.ogomez92.vibessh.ssh.SshConnector
import com.ogomez92.vibessh.system.AccessibilityAnnouncer
import com.ogomez92.vibessh.system.AppVisibility
import com.ogomez92.vibessh.system.Notifier
import com.ogomez92.vibessh.terminal.terminalOutputToPlainText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** The raw outcome of running a command over SSH. */
data class ExecResult(val exitCode: Int?, val stdout: String, val stderr: String, val signal: String?)

/**
 * Runs saved macros: connect, execute one command on a non-interactive channel, capture its output
 * and exit status, then tell the user what happened (speech in the foreground, a notification in
 * the background).
 */
class MacroRunner(
    private val scope: CoroutineScope,
    private val servers: SecureListStore<ServerProfile>,
    private val runs: SecureListStore<MacroRun>,
    private val connector: SshConnector,
    private val settings: StateFlow<AppSettings>,
    private val announcer: AccessibilityAnnouncer,
    private val notifier: Notifier,
    private val visibility: AppVisibility,
) {
    private val _running = MutableStateFlow<Set<String>>(emptySet())
    /** Ids of macros currently running. */
    val running: StateFlow<Set<String>> = _running.asStateFlow()

    /** Starts [macro] and returns the id of its run record, which appears in [runs] right away. */
    fun run(macro: Macro): String {
        val runId = newId()
        _running.update { it + macro.id }
        scope.launch {
            try {
                execute(runId, macro)
            } finally {
                _running.update { it - macro.id }
            }
        }
        return runId
    }

    private suspend fun execute(runId: String, macro: Macro) {
        val profile = servers.find(macro.serverId)
        var run = MacroRun(
            id = runId,
            macroId = macro.id,
            macroName = macro.name,
            serverName = profile?.displayName ?: "a deleted server",
            command = macro.command,
            usedTty = macro.useTty,
            startedAt = System.currentTimeMillis(),
        )
        runs.update { list -> (listOf(run) + list).take(MAX_STORED_RUNS) }
        run = try {
            requireNotNull(profile) { "The server for this macro was deleted" }
            val result = exec(profile, macro.command, macro.timeoutSeconds, macro.useTty)
            run.copy(
                status = if (result.exitCode == 0) MacroRunStatus.Succeeded else MacroRunStatus.Failed,
                exitCode = result.exitCode,
                stdout = result.stdout,
                stderr = result.stderr,
                error = when {
                    result.signal != null -> "Killed by signal ${result.signal}"
                    result.exitCode == null -> "No exit status reported"
                    else -> null
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            run.copy(status = MacroRunStatus.Failed, error = e.message ?: e.javaClass.simpleName)
        }.copy(finishedAt = System.currentTimeMillis())
        runs.upsert(run)
        report(run)
    }

    private suspend fun exec(profile: ServerProfile, command: String, timeoutSeconds: Int, useTty: Boolean): ExecResult {
        val client = connector.connect(profile, CredentialCache(), settings.value.keepAliveSeconds)
        // Closing the connection is the only way to unblock SSHJ's stream reads on timeout.
        var timedOut = false
        val watchdog = scope.launch(Dispatchers.IO) {
            delay(timeoutSeconds * 1000L)
            timedOut = true
            runCatching { client.disconnect() }
        }
        try {
            return runCommand(client, command, useTty)
        } catch (e: Exception) {
            if (timedOut) throw MacroTimeoutException(timeoutSeconds)
            throw e
        } finally {
            watchdog.cancel()
            withContext(Dispatchers.IO) { runCatching { client.disconnect() } }
        }
    }

    private suspend fun runCommand(client: SSHClient, command: String, useTty: Boolean): ExecResult = withContext(Dispatchers.IO) {
        client.startSession().use { session ->
            // With a TTY the server merges stderr into stdout and adds terminal codes, removed below.
            if (useTty) session.allocatePTY(TTY_TYPE, TTY_COLUMNS, TTY_ROWS, 0, 0, emptyMap())
            val cmd = session.exec(command)
            coroutineScope {
                val stdout = async { cmd.inputStream.readCapped(stripTerminalCodes = useTty) }
                val stderr = async { cmd.errorStream.readCapped(stripTerminalCodes = useTty) }
                val out = stdout.await()
                val err = stderr.await()
                cmd.join(EXIT_STATUS_WAIT_SECONDS, TimeUnit.SECONDS)
                ExecResult(cmd.exitStatus, out, err, cmd.exitSignal?.name)
            }
        }
    }

    private fun report(run: MacroRun) {
        if (visibility.isForeground) {
            announcer.announce(run.summary)
        } else {
            notifier.macroFinished(run)
        }
    }

    private class MacroTimeoutException(seconds: Int) : Exception("Timed out after $seconds seconds")

    private companion object {
        const val MAX_STORED_RUNS = 50
        const val MAX_OUTPUT_CHARS = 64 * 1024
        const val EXIT_STATUS_WAIT_SECONDS = 5L
        const val TTY_TYPE = "xterm-256color"
        // Wide enough that programs formatting to the terminal width (ls, ps) do not truncate.
        const val TTY_COLUMNS = 200
        const val TTY_ROWS = 50
    }

    /** Reads the whole stream but keeps only the last [MAX_OUTPUT_CHARS] characters. */
    private fun InputStream.readCapped(stripTerminalCodes: Boolean): String {
        val bytes = readBytes()
        val text = if (stripTerminalCodes) terminalOutputToPlainText(bytes) else bytes.decodeToString()
        return if (text.length <= MAX_OUTPUT_CHARS) text else "… (earlier output trimmed)\n" + text.takeLast(MAX_OUTPUT_CHARS)
    }
}
