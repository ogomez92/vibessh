package com.ogomez92.vibessh.ui.files

import com.ogomez92.vibessh.sftp.RemoteEntry
import com.ogomez92.vibessh.sftp.RemoteFiles
import com.ogomez92.vibessh.sftp.RemotePath
import com.ogomez92.vibessh.ssh.SessionState
import com.ogomez92.vibessh.ssh.SshSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowserState(
    val session: SshSession? = null,
    val connected: Boolean = false,
    val status: String? = null,
    val path: String? = null,
    val entries: List<RemoteEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** Folder navigation over a session's SFTP channel. Remembers the last folder per session. */
class RemoteBrowser(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private val lastPaths = mutableMapOf<String, String>()

    /** Follows whichever session [sessions] emits, listing its last folder once it is connected. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun bind(sessions: Flow<SshSession?>) = scope.launch {
        sessions.collectLatest { session ->
            if (session == null) {
                _state.value = BrowserState()
                return@collectLatest
            }
            session.state.collectLatest { sessionState ->
                val connected = sessionState == SessionState.Connected
                _state.update {
                    if (it.session == session) {
                        it.copy(connected = connected, status = sessionState.label)
                    } else {
                        BrowserState(session = session, connected = connected, status = sessionState.label)
                    }
                }
                if (connected) open(lastPaths[session.id])
            }
        }
    }

    /** Lists [path], or the home folder when null. */
    fun open(path: String?) {
        val session = _state.value.session ?: return
        loadJob?.cancel()
        loadJob = scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val sftp = session.sftp()
                val target = path ?: RemoteFiles.home(sftp)
                val entries = RemoteFiles.list(sftp, target)
                    .sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
                lastPaths[session.id] = target
                _state.update { it.copy(path = target, entries = entries, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = "Cannot open ${path ?: "home folder"}: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    fun up() {
        _state.value.path?.let(RemotePath::parent)?.let(::open)
    }

    fun refresh() = open(_state.value.path)
}
