package com.ogomez92.vibessh.ui.share

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.sftp.Transfer
import com.ogomez92.vibessh.ssh.SshSession
import com.ogomez92.vibessh.ui.files.RemoteBrowser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Destinations offered when files are shared into the app. */
sealed interface ShareTarget {
    val label: String

    data class Live(val session: SshSession) : ShareTarget {
        override val label get() = "${session.profile.displayName} (connected)"
    }

    data class Saved(val profile: ServerProfile) : ShareTarget {
        override val label get() = profile.displayName
    }
}

class ShareViewModel(private val container: AppContainer, val uris: List<Uri>) : ViewModel() {
    val fileNames: List<String> = uris.map(container.transfers::displayName)

    val targets: StateFlow<List<ShareTarget>> = combine(container.sessions.sessions, container.servers.items) { sessions, servers ->
        val live = sessions.filter { it.state.value.isLive }
        live.map { ShareTarget.Live(it) } +
            servers.filter { server -> live.none { it.profile.id == server.id } }.map { ShareTarget.Saved(it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val chosen = MutableStateFlow<SshSession?>(null)
    val chosenSession: StateFlow<SshSession?> = chosen.asStateFlow()
    val browser = RemoteBrowser(viewModelScope).also { it.bind(chosen) }

    private val transferId = MutableStateFlow<String?>(null)
    val transfer: StateFlow<Transfer?> = combine(container.transfers.transfers, transferId) { list, id ->
        list.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True when this screen opened the connection and should close it afterwards. */
    private var openedSession = false

    fun choose(target: ShareTarget) {
        chosen.value = when (target) {
            is ShareTarget.Live -> target.session
            is ShareTarget.Saved -> {
                openedSession = true
                container.sessions.connect(target.profile)
            }
        }
    }

    fun back() {
        closeIfOpenedHere()
        chosen.value = null
    }

    fun uploadHere() {
        val session = chosen.value ?: return
        val path = browser.state.value.path ?: return
        val id = container.transfers.upload(session, uris, path)
        transferId.value = id
        // Close a connection made just for this upload once it is done, even if the screen is gone.
        if (openedSession) {
            container.appScope.launch {
                container.transfers.transfers.map { list -> list.firstOrNull { it.id == id } }
                    .filterNotNull()
                    .first { it.isFinished }
                container.sessions.close(session.id)
            }
            openedSession = false
        }
    }

    private fun closeIfOpenedHere() {
        if (openedSession) chosen.value?.let { container.sessions.close(it.id) }
        openedSession = false
    }

    override fun onCleared() {
        if (transferId.value == null) closeIfOpenedHere()
    }
}
