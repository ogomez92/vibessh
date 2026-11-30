package com.ogomez92.vibessh.ui.macros

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.MacroRun
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.newId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MacroRow(val macro: Macro, val serverName: String?, val running: Boolean, val lastRun: MacroRun?)

class MacrosViewModel(private val container: AppContainer) : ViewModel() {

    val rows: StateFlow<List<MacroRow>?> = combine(
        container.macros.items,
        container.servers.items,
        container.macroRunner.running,
        container.macroRuns.items,
    ) { macros, servers, running, runs ->
        macros.sortedBy { it.name.lowercase() }.map { macro ->
            MacroRow(
                macro = macro,
                serverName = servers.firstOrNull { it.id == macro.serverId }?.displayName,
                running = macro.id in running,
                lastRun = runs.firstOrNull { it.macroId == macro.id },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val recentRuns: StateFlow<List<MacroRun>> = container.macroRuns.items
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Starts the macro and returns the run id to show. */
    fun run(macro: Macro): String = container.macroRunner.run(macro)

    fun delete(macro: Macro) {
        viewModelScope.launch {
            container.macros.remove(macro.id)
            container.macroRuns.update { runs -> runs.filterNot { it.macroId == macro.id } }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { container.macroRuns.update { runs -> runs.filter { it.finishedAt == null } } }
    }
}

data class MacroForm(
    val name: String = "",
    val serverId: String? = null,
    val command: String = "",
    val timeoutSeconds: String = Macro.DEFAULT_MACRO_TIMEOUT_SECONDS.toString(),
    val useTty: Boolean = false,
    val showErrors: Boolean = false,
) {
    val nameError: String? get() = if (name.isBlank()) "Give the macro a name" else null
    val serverError: String? get() = if (serverId == null) "Choose a server" else null
    val commandError: String? get() = if (command.isBlank()) "Enter the command to run" else null
    val timeoutError: String?
        get() = if (timeoutSeconds.toIntOrNull()?.takeIf { it in 1..86_400 } == null) "Enter 1 to 86400 seconds" else null
    val isValid: Boolean get() = listOf(nameError, serverError, commandError, timeoutError).all { it == null }
}

class MacroEditViewModel(private val container: AppContainer, private val macroId: String?) : ViewModel() {
    private val _form = MutableStateFlow(MacroForm())
    val form: StateFlow<MacroForm> = _form.asStateFlow()
    val isNew = macroId == null

    val servers: StateFlow<List<ServerProfile>> = container.servers.items
        .map { list -> list.sortedBy { it.displayName.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        macroId?.let { id ->
            viewModelScope.launch {
                container.macros.find(id)?.let { m ->
                    _form.value = MacroForm(m.name, m.serverId, m.command, m.timeoutSeconds.toString(), m.useTty)
                }
            }
        }
    }

    fun edit(transform: (MacroForm) -> MacroForm) = _form.update(transform)

    fun save(onSaved: () -> Unit) {
        val f = _form.value
        if (!f.isValid) {
            _form.update { it.copy(showErrors = true) }
            return
        }
        viewModelScope.launch {
            container.macros.upsert(
                Macro(
                    id = macroId ?: newId(),
                    name = f.name.trim(),
                    serverId = requireNotNull(f.serverId),
                    command = f.command.trim(),
                    timeoutSeconds = f.timeoutSeconds.toInt(),
                    useTty = f.useTty,
                ),
            )
            onSaved()
        }
    }
}

class MacroRunViewModel(private val container: AppContainer, runId: String) : ViewModel() {
    val run: StateFlow<MacroRun?> = container.macroRuns.items
        .map { runs -> runs.firstOrNull { it.id == runId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun copy(text: String) {
        container.clipboard.copy("Macro output", text)
        container.announcer.announce("Output copied")
    }

    /** Runs the same macro again; returns the new run id, or null if the macro was deleted. */
    suspend fun runAgain(): String? {
        val macroId = run.value?.macroId ?: return null
        val macro = container.macros.find(macroId) ?: return null
        return container.macroRunner.run(macro)
    }
}
