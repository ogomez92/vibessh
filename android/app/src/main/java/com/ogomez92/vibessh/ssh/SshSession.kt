package com.ogomez92.vibessh.ssh

import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.newId
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.system.NetworkMonitor
import com.ogomez92.vibessh.terminal.SessionSpeech
import com.ogomez92.vibessh.terminal.SpeechPolicy
import com.ogomez92.vibessh.terminal.TerminalController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.DisconnectReason
import net.schmizz.sshj.common.SSHException
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.userauth.UserAuthException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.min
import kotlin.time.Duration.Companion.minutes

sealed interface SessionState {
    val label: String
    val isLive: Boolean get() = this !is Disconnected

    data object Connecting : SessionState {
        override val label = "Connecting"
    }

    data object Connected : SessionState {
        override val label = "Connected"
    }

    data class Reconnecting(val attempt: Int, val reason: String) : SessionState {
        override val label = "$reason. Reconnecting, attempt $attempt"
    }

    data class Disconnected(val reason: String) : SessionState {
        override val label = reason
    }
}

/**
 * One interactive SSH connection: a PTY shell feeding a terminal emulator, plus on-demand SFTP.
 * Reconnects automatically when an established connection drops (network change, sleep...).
 *
 * Public methods must be called on the main thread.
 */
class SshSession(
    val profile: ServerProfile,
    private val scope: CoroutineScope,
    private val connector: SshConnector,
    private val network: NetworkMonitor,
    private val settings: () -> AppSettings,
    speechPolicy: SpeechPolicy,
    speak: (String) -> Unit,
) {
    val id: String = newId()

    private val _state = MutableStateFlow<SessionState>(SessionState.Connecting)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    val terminal = TerminalController(settings().scrollbackLines, ::sendBytes)
    val speech = SessionSpeech(scope, terminal, speechPolicy, speak)

    private val credentials = CredentialCache()
    @Volatile private var client: SSHClient? = null
    @Volatile private var shell: Session.Shell? = null
    private var outbox: Channel<ByteArray>? = null
    private var job: Job? = null
    private val sftpLock = Mutex()
    private var sftp: SFTPClient? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { runConnectionLoop() }
    }

    /** Sends text the user typed (its echo will not be spoken unless the user wants it). */
    fun type(text: String) {
        speech.onUserTyped(text)
        send(text)
    }

    fun send(text: String) = sendBytes(text.toByteArray(Charsets.UTF_8))

    fun paste(text: String) = terminal.paste(text)

    fun resize(columns: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int) {
        if (!terminal.resize(columns, rows, cellWidthPx, cellHeightPx)) return
        val currentShell = shell ?: return
        scope.launch(Dispatchers.IO) {
            runCatching { currentShell.changeWindowDimensions(columns, rows, columns * cellWidthPx, rows * cellHeightPx) }
        }
    }

    /** The SFTP channel of this connection, opened on first use. */
    suspend fun sftp(): SFTPClient = sftpLock.withLock {
        sftp?.let { return it }
        val connected = client?.takeIf { it.isConnected && state.value == SessionState.Connected }
            ?: throw IOException("${profile.displayName} is not connected")
        withContext(Dispatchers.IO) { connected.newSFTPClient() }.also { sftp = it }
    }

    fun close() {
        job?.cancel()
        job = null
        _state.value = SessionState.Disconnected("Disconnected")
        scope.launch { closeConnection() }
    }

    fun reconnect() {
        if (state.value is SessionState.Disconnected) start()
    }

    private fun sendBytes(bytes: ByteArray) {
        outbox?.trySend(bytes)
    }

    private suspend fun runConnectionLoop() {
        var attempt = 0
        var everConnected = false
        var reason = ""
        while (true) {
            _state.value = if (attempt == 0) SessionState.Connecting else SessionState.Reconnecting(attempt, reason)
            try {
                val connected = connector.connect(profile, credentials, settings().keepAliveSeconds)
                client = connected
                // Separates the old shell from the new one on screen (not spoken; the state change is).
                if (everConnected) terminal.append(RECONNECT_MARKER)
                everConnected = true
                attempt = 0
                if (runShell(connected) == ShellEnd.Exited) {
                    _state.value = SessionState.Disconnected("Session ended")
                    return
                }
                reason = "Connection lost"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reason = describe(e)
                if (!everConnected || isPermanent(e)) {
                    _state.value = SessionState.Disconnected(reason)
                    return
                }
            } finally {
                closeConnection()
            }
            if (!settings().autoReconnect || attempt >= MAX_RECONNECT_ATTEMPTS) {
                _state.value = SessionState.Disconnected(reason)
                return
            }
            attempt++
            _state.value = SessionState.Reconnecting(attempt, reason)
            delay(min(MAX_BACKOFF_MS, 1_000L shl min(attempt, 5)))
            network.awaitOnline(5.minutes)
        }
    }

    private suspend fun runShell(connected: SSHClient): ShellEnd {
        val session = withContext(Dispatchers.IO) {
            connected.startSession().apply {
                allocatePTY(TERMINAL_TYPE, terminal.columns, terminal.rows, 0, 0, emptyMap())
            }
        }
        val remoteShell = withContext(Dispatchers.IO) { session.startShell() }
        val box = Channel<ByteArray>(Channel.UNLIMITED)
        shell = remoteShell
        outbox = box
        _state.value = SessionState.Connected
        val writer = scope.launch(Dispatchers.IO) {
            val out = remoteShell.outputStream
            for (bytes in box) {
                out.write(bytes)
                out.flush()
            }
        }
        if (profile.startupCommand.isNotBlank()) send(profile.startupCommand + "\r")
        try {
            withContext(Dispatchers.IO) {
                val input = remoteShell.inputStream
                val buffer = ByteArray(READ_BUFFER_BYTES)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    val chunk = buffer.copyOf(count)
                    withContext(Dispatchers.Main) { onIncoming(chunk) }
                }
            }
        } catch (e: IOException) {
            return ShellEnd.Lost
        } finally {
            outbox = null
            shell = null
            box.close()
            writer.cancel()
            withContext(NonCancellable + Dispatchers.IO) { runCatching { session.close() } }
        }
        return if (connected.isConnected) ShellEnd.Exited else ShellEnd.Lost
    }

    private fun onIncoming(chunk: ByteArray) {
        terminal.append(chunk)
        speech.onOutput(chunk)
    }

    private suspend fun closeConnection() {
        val oldSftp = sftpLock.withLock { sftp.also { sftp = null } }
        val oldClient = client
        client = null
        withContext(NonCancellable + Dispatchers.IO) {
            runCatching { oldSftp?.close() }
            runCatching { oldClient?.disconnect() }
        }
    }

    private enum class ShellEnd { Exited, Lost }

    private fun isPermanent(e: Exception): Boolean =
        e is UserAuthException || e is SshSetupException ||
            (e is SSHException && e.disconnectReason == DisconnectReason.HOST_KEY_NOT_VERIFIABLE)

    private fun describe(e: Exception): String = when {
        e is UnknownHostException -> "Cannot find host ${profile.host}"
        e is ConnectException -> "Connection refused by ${profile.host}:${profile.port}"
        e is NoRouteToHostException -> "No route to ${profile.host}"
        e is SocketTimeoutException -> "Connection to ${profile.host} timed out"
        e is UserAuthException -> "Authentication failed for ${profile.username}"
        e is SSHException && e.disconnectReason == DisconnectReason.HOST_KEY_NOT_VERIFIABLE -> "Host key was not accepted"
        else -> e.message ?: e.javaClass.simpleName
    }

    private companion object {
        const val TERMINAL_TYPE = "xterm-256color"
        const val READ_BUFFER_BYTES = 32 * 1024
        const val MAX_RECONNECT_ATTEMPTS = 30
        const val MAX_BACKOFF_MS = 30_000L
        val RECONNECT_MARKER = "\r\n\u001b[7m[reconnected]\u001b[0m\r\n".toByteArray()
    }
}
