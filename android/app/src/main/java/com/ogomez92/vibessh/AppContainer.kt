package com.ogomez92.vibessh

import android.content.Context
import com.ogomez92.vibessh.data.backup.BackupManager
import com.ogomez92.vibessh.data.crypto.SecretCipher
import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.MacroRun
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.data.settings.SettingsRepository
import com.ogomez92.vibessh.data.sshimport.SshImporter
import com.ogomez92.vibessh.data.store.SecureListStore
import com.ogomez92.vibessh.macros.MacroRunner
import com.ogomez92.vibessh.service.BackgroundWork
import com.ogomez92.vibessh.service.SessionService
import com.ogomez92.vibessh.sftp.TransferManager
import com.ogomez92.vibessh.ssh.AppHostKeyVerifier
import com.ogomez92.vibessh.ssh.SessionManager
import com.ogomez92.vibessh.ssh.SshConnector
import com.ogomez92.vibessh.ssh.UserPrompter
import com.ogomez92.vibessh.system.AccessibilityAnnouncer
import com.ogomez92.vibessh.system.AppVisibility
import com.ogomez92.vibessh.system.Clipboard
import com.ogomez92.vibessh.system.NetworkMonitor
import com.ogomez92.vibessh.system.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Process-wide object graph. Created once by [VibeSshApp]. */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    /** Main-thread scope for sessions and app-wide coordination; lives as long as the process. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val storageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cipher = SecretCipher()
    val servers = SecureListStore(appContext, "servers.enc", ServerProfile.serializer(), cipher, storageScope)
    val keys = SecureListStore(appContext, "keys.enc", SshKey.serializer(), cipher, storageScope)
    val knownHosts = SecureListStore(appContext, "known_hosts.enc", KnownHost.serializer(), cipher, storageScope)
    val macros = SecureListStore(appContext, "macros.enc", Macro.serializer(), cipher, storageScope)
    val macroRuns = SecureListStore(appContext, "macro_runs.enc", MacroRun.serializer(), cipher, storageScope)

    val settings = SettingsRepository(appContext)
    val currentSettings: StateFlow<AppSettings> = settings.settings.stateIn(appScope, SharingStarted.Eagerly, AppSettings())

    val visibility = AppVisibility()
    val announcer = AccessibilityAnnouncer(appContext)
    val notifier = Notifier(appContext)
    val clipboard = Clipboard(appContext)
    val prompter = UserPrompter()
    private val network = NetworkMonitor(appContext)

    private val connector = SshConnector(servers, keys, AppHostKeyVerifier(knownHosts, prompter), prompter)

    val sessions = SessionManager(appScope, connector, network, currentSettings, announcer, visibility, notifier)
    val transfers = TransferManager(appContext, appScope, announcer, notifier, visibility)
    val macroRunner = MacroRunner(appScope, servers, macroRuns, connector, currentSettings, announcer, notifier, visibility)
    val backup = BackupManager(appContext.contentResolver, servers, keys, macros, knownHosts)
    val sshImporter = SshImporter(appContext, servers, keys, knownHosts)

    val backgroundWork: Flow<BackgroundWork> = combine(
        sessions.liveCount,
        transfers.hasActive,
        macroRunner.running.map { it.size },
    ) { live, transferring, macrosRunning -> BackgroundWork(live, transferring, macrosRunning) }
        .distinctUntilChanged()

    init {
        appScope.launch {
            backgroundWork.map { it.isActive }.distinctUntilChanged().collect { active ->
                if (active) SessionService.start(appContext)
            }
        }
        appScope.launch {
            prompter.pending.map { it.isNotEmpty() }.distinctUntilChanged().collect { waiting ->
                notifier.inputNeeded(waiting && !visibility.isForeground)
            }
        }
        transfers.cleanShareCache()
    }
}
