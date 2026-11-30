package com.ogomez92.vibessh.system

import android.Manifest
import android.annotation.SuppressLint
import android.os.Build
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ogomez92.vibessh.MainActivity
import com.ogomez92.vibessh.R
import com.ogomez92.vibessh.data.model.MacroRun
import com.ogomez92.vibessh.data.model.MacroRunStatus

/** Where a notification tap should take the user. */
sealed interface DeepLink {
    data object Terminal : DeepLink
    data object Prompt : DeepLink
    data class MacroRunResult(val runId: String) : DeepLink

    fun toUri(): String = when (this) {
        Terminal -> "vibessh://terminal"
        Prompt -> "vibessh://prompt"
        is MacroRunResult -> "vibessh://macro-run/$runId"
    }

    companion object {
        const val EXTRA = "com.ogomez92.vibessh.DEEP_LINK"

        fun parse(value: String?): DeepLink? = when {
            value == null -> null
            value == Terminal.toUri() -> Terminal
            value == Prompt.toUri() -> Prompt
            value.startsWith("vibessh://macro-run/") -> MacroRunResult(value.substringAfterLast('/'))
            else -> null
        }
    }
}

class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    init {
        val system = context.getSystemService(NotificationManager::class.java)
        system.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_SESSIONS, "Active connections", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while SSH sessions, macros or transfers keep running in the background."
                },
                NotificationChannel(CHANNEL_MACRO_SUCCESS, "Macro succeeded", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_MACRO_FAILURE, "Macro failed", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_TRANSFERS, "File transfers", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_ATTENTION, "Input needed", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "A connection is waiting for a password or a host key confirmation."
                },
                NotificationChannel(CHANNEL_CONNECTION, "Connection lost", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    fun sessionsNotification(title: String, text: String, disconnectAllIntent: PendingIntent): Notification =
        NotificationCompat.Builder(context, CHANNEL_SESSIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(DeepLink.Terminal))
            .addAction(0, "Disconnect all", disconnectAllIntent)
            .build()

    fun macroFinished(run: MacroRun) {
        val failed = run.status == MacroRunStatus.Failed
        val output = (if (failed && run.stderr.isNotBlank()) run.stderr else run.stdout).trim()
        val notification = NotificationCompat.Builder(context, if (failed) CHANNEL_MACRO_FAILURE else CHANNEL_MACRO_SUCCESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(run.summary)
            .setContentText(output.lineSequence().lastOrNull { it.isNotBlank() } ?: run.command)
            .setStyle(NotificationCompat.BigTextStyle().bigText(output.takeLast(MAX_NOTIFICATION_TEXT).ifEmpty { run.command }))
            .setCategory(if (failed) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp(DeepLink.MacroRunResult(run.id)))
            .build()
        notify(run.id.hashCode(), notification)
    }

    fun transferFinished(title: String, text: String) {
        notify(
            title.hashCode(),
            NotificationCompat.Builder(context, CHANNEL_TRANSFERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openApp(null))
                .build(),
        )
    }

    fun connectionLost(serverName: String, reason: String) {
        notify(
            serverName.hashCode(),
            NotificationCompat.Builder(context, CHANNEL_CONNECTION)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Disconnected from $serverName")
                .setContentText(reason)
                .setAutoCancel(true)
                .setContentIntent(openApp(DeepLink.Terminal))
                .build(),
        )
    }

    fun inputNeeded(show: Boolean) {
        if (!show) {
            manager.cancel(ID_ATTENTION)
            return
        }
        notify(
            ID_ATTENTION,
            NotificationCompat.Builder(context, CHANNEL_ATTENTION)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("VibeSSH needs your input")
                .setContentText("A connection is waiting for a password or host key confirmation.")
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(openApp(DeepLink.Prompt))
                .build(),
        )
    }

    private fun notify(id: Int, notification: Notification) {
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            manager.areNotificationsEnabled()
        }
        @SuppressLint("MissingPermission") // Checked just above.
        if (allowed) manager.notify(id, notification)
    }

    private fun openApp(link: DeepLink?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply { link?.let { putExtra(DeepLink.EXTRA, it.toUri()) } }
        return PendingIntent.getActivity(
            context,
            link?.toUri().hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ID_SESSIONS = 1
        private const val ID_ATTENTION = 2
        private const val MAX_NOTIFICATION_TEXT = 4_000
        private const val CHANNEL_SESSIONS = "sessions"
        private const val CHANNEL_MACRO_SUCCESS = "macro_success"
        private const val CHANNEL_MACRO_FAILURE = "macro_failure"
        private const val CHANNEL_TRANSFERS = "transfers"
        private const val CHANNEL_ATTENTION = "attention"
        private const val CHANNEL_CONNECTION = "connection"
    }
}
