package com.ogomez92.vibessh.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.newId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ServerRow(val profile: ServerProfile, val connected: Boolean)

class ServersViewModel(private val container: AppContainer) : ViewModel() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val liveServerIds = container.sessions.sessions.flatMapLatest { sessions ->
        if (sessions.isEmpty()) {
            flowOf(emptySet())
        } else {
            combine(sessions.map { s -> s.state.map { state -> s.profile.id.takeIf { state.isLive } } }) { ids ->
                ids.filterNotNull().toSet()
            }
        }
    }

    val servers: StateFlow<List<ServerRow>?> = combine(container.servers.items, liveServerIds) { profiles, live ->
        profiles
            .sortedWith(compareByDescending<ServerProfile> { it.lastConnectedAt ?: 0L }.thenBy { it.displayName.lowercase() })
            .map { ServerRow(it, it.id in live) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Opens a terminal: switches to an existing session for this server unless [newSession]. */
    fun connect(profile: ServerProfile, newSession: Boolean = false) {
        val existing = if (newSession) null else container.sessions.findLive(profile.id)
        if (existing != null) container.sessions.select(existing.id) else container.sessions.connect(profile)
    }

    fun duplicate(profile: ServerProfile) {
        viewModelScope.launch {
            container.servers.upsert(profile.copy(id = newId(), name = "${profile.displayName} copy", lastConnectedAt = null))
        }
    }

    fun delete(profile: ServerProfile) {
        viewModelScope.launch { container.servers.remove(profile.id) }
    }
}
