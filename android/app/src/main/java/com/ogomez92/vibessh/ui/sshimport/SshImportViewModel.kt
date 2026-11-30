package com.ogomez92.vibessh.ui.sshimport

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.sshimport.SshBundle
import com.ogomez92.vibessh.data.sshimport.SshImportPlan
import com.ogomez92.vibessh.data.sshimport.SshImportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SshImportState {
    data object Choose : SshImportState
    data object Working : SshImportState
    data class Preview(val plan: SshImportPlan) : SshImportState
    data class Done(val result: SshImportResult) : SshImportState
    data class Failed(val message: String) : SshImportState
}

/** What the user picked on the preview screen. */
data class SshImportChoices(
    val selectedServers: Set<String> = emptySet(),
    val userNames: Map<String, String> = emptyMap(),
    val passphrases: Map<String, String> = emptyMap(),
)

class SshImportViewModel(private val container: AppContainer) : ViewModel() {
    private val importer = container.sshImporter

    private val _state = MutableStateFlow<SshImportState>(SshImportState.Choose)
    val state: StateFlow<SshImportState> = _state.asStateFlow()

    private val _choices = MutableStateFlow(SshImportChoices())
    val choices: StateFlow<SshImportChoices> = _choices.asStateFlow()

    fun loadZip(uri: Uri) = load { importer.readZip(uri) }

    fun loadFolder(uri: Uri) = load { importer.readFolder(uri) }

    private fun load(read: suspend () -> SshBundle) {
        _state.value = SshImportState.Working
        viewModelScope.launch {
            try {
                val plan = importer.plan(read())
                if (plan.isEmpty) {
                    _state.value = SshImportState.Failed(
                        "No config file, private keys or known hosts were found. Choose a zip of your .ssh folder.",
                    )
                    return@launch
                }
                // Servers already saved start unticked, so importing twice does not duplicate them.
                _choices.value = SshImportChoices(selectedServers = plan.servers.filter { it.duplicateOf == null }.map { it.alias }.toSet())
                _state.value = SshImportState.Preview(plan)
                container.announcer.announce(
                    "Found ${plan.servers.size} servers, ${plan.keys.size} keys and ${plan.knownHosts.size} known hosts",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = SshImportState.Failed("Could not read the import: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun toggleServer(alias: String) = _choices.update {
        it.copy(selectedServers = if (alias in it.selectedServers) it.selectedServers - alias else it.selectedServers + alias)
    }

    fun setUserName(alias: String, value: String) = _choices.update { it.copy(userNames = it.userNames + (alias to value)) }

    fun setPassphrase(path: String, value: String) = _choices.update { it.copy(passphrases = it.passphrases + (path to value)) }

    /** Selected servers that still need a user name before they can be imported. */
    fun missingUsers(plan: SshImportPlan, choices: SshImportChoices): List<String> =
        plan.servers.filter { it.alias in choices.selectedServers && it.user == null && choices.userNames[it.alias].isNullOrBlank() }
            .map { it.alias }

    fun import() {
        val plan = (state.value as? SshImportState.Preview)?.plan ?: return
        val choices = _choices.value
        _state.value = SshImportState.Working
        viewModelScope.launch {
            val result = importer.import(plan, choices.selectedServers, choices.userNames, choices.passphrases)
            _state.value = SshImportState.Done(result)
            container.announcer.announce(result.summary)
        }
    }

    fun startOver() {
        _state.value = SshImportState.Choose
        _choices.value = SshImportChoices()
    }
}
