package com.ogomez92.vibessh.ssh

import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.system.AccessibilityAnnouncer
import com.ogomez92.vibessh.system.AppVisibility
import com.ogomez92.vibessh.system.NetworkMonitor
import com.ogomez92.vibessh.system.Notifier
import com.ogomez92.vibessh.terminal.SpeechPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Every open terminal session, and which one is in front. Main thread only. */
class SessionManager(
    private val scope: CoroutineScope,
    private val connector: SshConnector,
    private val network: NetworkMonitor,
    private val settings: StateFlow<AppSettings>,
    private val announcer: AccessibilityAnnouncer,
    private val visibility: AppVisibility,
    private val notifier: Notifier,
) {
    private val _sessions = MutableStateFlow<List<SshSession>>(emptyList())
    val sessions: StateFlow<List<SshSession>> = _sessions.asStateFlow()

    private val activeId = MutableStateFlow<String?>(null)
    val activeSession: StateFlow<SshSession?> = combine(_sessions, activeId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.lastOrNull()
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Number of sessions that are connected or trying to connect. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val liveCount: Flow<Int> = _sessions.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(0) else combine(list.map { it.state }) { states -> states.count { it.isLive } }
    }.distinctUntilChanged()

    private val observers = mutableMapOf<String, Job>()

    fun connect(profile: ServerProfile): SshSession {
        lateinit var session: SshSession
        session = SshSession(
            profile = profile,
            scope = scope,
            connector = connector,
            network = network,
            settings = { settings.value },
            speechPolicy = policyFor { session },
            speak = announcer::announce,
        )
        _sessions.update { it + session }
        activeId.value = session.id
        observers[session.id] = scope.launch { observe(session) }
        session.start()
        return session
    }

    /** A connected (or connecting) session for this server, if there is one. */
    fun findLive(profileId: String): SshSession? =
        _sessions.value.lastOrNull { it.profile.id == profileId && it.state.value.isLive }

    fun find(sessionId: String): SshSession? = _sessions.value.firstOrNull { it.id == sessionId }

    fun select(sessionId: String) {
        if (find(sessionId) != null) activeId.value = sessionId
    }

    /** Cycles through sessions; [step] is +1 for next and -1 for previous. */
    fun cycle(step: Int) {
        val list = _sessions.value
        if (list.size < 2) return
        val current = list.indexOf(activeSession.value).coerceAtLeast(0)
        val next = list[(current + step).mod(list.size)]
        activeId.value = next.id
        announce("${next.profile.displayName}, ${next.state.value.label}")
    }

    fun close(sessionId: String) {
        val session = find(sessionId) ?: return
        observers.remove(sessionId)?.cancel()
        session.close()
        _sessions.update { list -> list - session }
    }

    fun closeAll() {
        _sessions.value.forEach { close(it.id) }
    }

    private suspend fun observe(session: SshSession) {
        session.state.drop(1).collect { state ->
            val isActive = activeSession.value?.id == session.id
            val message = when (state) {
                SessionState.Connected -> "Connected to ${session.profile.displayName}"
                is SessionState.Reconnecting -> "${session.profile.displayName}: ${state.label}"
                is SessionState.Disconnected -> "${session.profile.displayName}: ${state.reason}"
                SessionState.Connecting -> null
            }
            if (message != null && isActive) announce(message)
            if (state is SessionState.Disconnected && state.reason != "Disconnected" && !visibility.isForeground) {
                notifier.connectionLost(session.profile.displayName, state.reason)
            }
        }
    }

    private fun announce(text: String) {
        if (visibility.isForeground || settings.value.announceInBackground) announcer.announce(text)
    }

    private fun policyFor(session: () -> SshSession) = object : SpeechPolicy {
        override val canSpeak: Boolean
            get() = settings.value.announceOutput &&
                activeSession.value?.id == session().id &&
                (visibility.isForeground || settings.value.announceInBackground)
        override val speakEcho: Boolean get() = settings.value.announceEcho
        override val cursorFeedback: Boolean get() = settings.value.cursorFeedback
        override val speakFullScreenApps: Boolean get() = settings.value.announceFullScreenApps
    }
}
