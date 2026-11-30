package com.ogomez92.vibessh.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.model.AuthMethod
import com.ogomez92.vibessh.data.model.DEFAULT_SSH_PORT
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.data.model.newId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerForm(
    val name: String = "",
    val host: String = "",
    val port: String = DEFAULT_SSH_PORT.toString(),
    val username: String = "",
    val authMethod: AuthMethod = AuthMethod.Password,
    val password: String = "",
    val savePassword: Boolean = true,
    val keyId: String? = null,
    val startupCommand: String = "",
    val showErrors: Boolean = false,
) {
    val hostError: String? get() = if (host.isBlank()) "Enter a host name or IP address" else null
    val portError: String?
        get() = if (port.toIntOrNull()?.takeIf { it in 1..65535 } == null) "Enter a port from 1 to 65535" else null
    val usernameError: String? get() = if (username.isBlank()) "Enter the user name" else null
    val keyError: String?
        get() = if (authMethod == AuthMethod.PublicKey && keyId == null) "Choose a key, or add one first" else null
    val isValid: Boolean get() = listOf(hostError, portError, usernameError, keyError).all { it == null }
}

class ServerEditViewModel(private val container: AppContainer, private val serverId: String?) : ViewModel() {
    private val _form = MutableStateFlow(ServerForm())
    val form: StateFlow<ServerForm> = _form.asStateFlow()

    val keys: StateFlow<List<SshKey>> = container.keys.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isNew: Boolean = serverId == null
    private var original: ServerProfile? = null

    init {
        serverId?.let { id ->
            viewModelScope.launch {
                container.servers.find(id)?.let { p ->
                    original = p
                    _form.value = ServerForm(
                        name = p.name,
                        host = p.host,
                        port = p.port.toString(),
                        username = p.username,
                        authMethod = p.authMethod,
                        password = p.password.orEmpty(),
                        savePassword = p.password != null,
                        keyId = p.keyId,
                        startupCommand = p.startupCommand,
                    )
                }
            }
        }
    }

    fun edit(transform: (ServerForm) -> ServerForm) = _form.update(transform)

    /** Saves the form; returns the saved profile, or null when the form has errors. */
    fun save(onSaved: (ServerProfile) -> Unit) {
        val f = _form.value
        if (!f.isValid) {
            _form.update { it.copy(showErrors = true) }
            return
        }
        val profile = ServerProfile(
            id = original?.id ?: newId(),
            name = f.name.trim(),
            host = f.host.trim(),
            port = f.port.toInt(),
            username = f.username.trim(),
            authMethod = f.authMethod,
            password = f.password.takeIf { f.authMethod == AuthMethod.Password && f.savePassword && it.isNotEmpty() },
            keyId = f.keyId.takeIf { f.authMethod == AuthMethod.PublicKey },
            startupCommand = f.startupCommand.trim(),
            lastConnectedAt = original?.lastConnectedAt,
        )
        viewModelScope.launch {
            container.servers.upsert(profile)
            onSaved(profile)
        }
    }

    fun saveAndConnect(onConnected: () -> Unit) = save { profile ->
        container.sessions.connect(profile)
        onConnected()
    }
}
