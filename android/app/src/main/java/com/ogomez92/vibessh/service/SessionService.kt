package com.ogomez92.vibessh.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ogomez92.vibessh.VibeSshApp
import com.ogomez92.vibessh.system.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

/** What currently needs the process to stay alive. */
data class BackgroundWork(val liveSessions: Int, val transfersActive: Boolean, val macrosRunning: Int) {
    val isActive: Boolean get() = liveSessions > 0 || transfersActive || macrosRunning > 0

    val description: String
        get() = listOfNotNull(
            liveSessions.takeIf { it > 0 }?.let { if (it == 1) "1 session" else "$it sessions" },
            "transferring files".takeIf { transfersActive },
            macrosRunning.takeIf { it > 0 }?.let { if (it == 1) "1 macro running" else "$it macros running" },
        ).joinToString(", ")
}

/**
 * Foreground service that keeps SSH connections alive while the app is in the background or the
 * screen is off. It holds no connection logic itself: sessions live in the app container, and this
 * service only keeps the process (and optionally CPU and Wi-Fi) awake while there is work.
 */
class SessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val container get() = (application as VibeSshApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground(BackgroundWork(0, false, 0))
        scope.launch {
            combine(container.backgroundWork, container.settings.settings.map { it.keepCpuAwake }) { work, keepAwake ->
                work to keepAwake
            }.distinctUntilChanged().collect { (work, keepAwake) ->
                if (!work.isActive) {
                    stopSelf()
                    return@collect
                }
                startInForeground(work)
                updateLocks(keepAwake)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT_ALL) container.sessions.closeAll()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        updateLocks(false)
        super.onDestroy()
    }

    private fun startInForeground(work: BackgroundWork) {
        val disconnect = PendingIntent.getService(
            this, 0,
            Intent(this, SessionService::class.java).setAction(ACTION_DISCONNECT_ALL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = container.notifier.sessionsNotification(
            title = "VibeSSH is keeping connections alive",
            text = work.description.ifEmpty { "Starting" },
            disconnectAllIntent = disconnect,
        )
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifier.ID_SESSIONS, notification, type)
    }

    // Held on purpose for as long as connections are open (the user can turn this off in Settings);
    // a timeout would silently drop SSH sessions while the screen is off.
    @SuppressLint("WakelockTimeout", "Wakelock")
    private fun updateLocks(keepAwake: Boolean) {
        if (keepAwake) {
            if (wakeLock == null) {
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VibeSSH:connections")
                    .apply { setReferenceCounted(false); acquire() }
            }
            if (wifiLock == null) {
                wifiLock = getSystemService(WifiManager::class.java)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "VibeSSH:connections")
                    .apply { setReferenceCounted(false); acquire() }
            }
        } else {
            wakeLock?.takeIf { it.isHeld }?.release()
            wifiLock?.takeIf { it.isHeld }?.release()
            wakeLock = null
            wifiLock = null
        }
    }

    companion object {
        private const val ACTION_DISCONNECT_ALL = "com.ogomez92.vibessh.DISCONNECT_ALL"

        fun start(context: Context) {
            // Can be refused when the app is in the background; work started there is user-initiated
            // from a visible screen, and reconnects happen while the service is already running.
            runCatching { ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java)) }
        }
    }
}
