package com.ogomez92.vibessh.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.backup.BackupCodec
import com.ogomez92.vibessh.data.backup.BackupException
import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.settings.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = container.currentSettings

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { container.settings.update(transform) }
    }
}

class KnownHostsViewModel(private val container: AppContainer) : ViewModel() {
    val hosts: StateFlow<List<KnownHost>?> = container.knownHosts.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun forget(host: KnownHost) {
        viewModelScope.launch { container.knownHosts.remove(host.id) }
        container.announcer.announce("Forgot ${host.host}")
    }
}

class BackupViewModel(private val container: AppContainer) : ViewModel() {

    /** Returns a message describing the outcome. */
    suspend fun export(target: Uri, password: String): String = try {
        container.backup.export(target, password.toCharArray())
        "Backup saved. Keep the password safe: without it the backup cannot be opened."
    } catch (e: BackupException) {
        e.message ?: "Backup failed"
    } catch (e: Exception) {
        "Backup failed: ${e.message}"
    }

    suspend fun restore(source: Uri, password: String): String = try {
        container.backup.restore(source, password.toCharArray()).toString()
    } catch (e: BackupException) {
        e.message ?: "Restore failed"
    } catch (e: Exception) {
        "Restore failed: ${e.message}"
    }

    val minPasswordLength = BackupCodec.MIN_PASSWORD_LENGTH
}
