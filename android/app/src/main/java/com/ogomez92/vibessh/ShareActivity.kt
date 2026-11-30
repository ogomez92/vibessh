package com.ogomez92.vibessh

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.ui.common.PromptHost
import com.ogomez92.vibessh.ui.share.ShareScreen
import com.ogomez92.vibessh.ui.theme.VibeSshTheme

/** Target of the system share sheet: uploads the shared files to a server. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as VibeSshApp).container
        val uris = sharedUris(intent)
        setContent {
            val settings by container.currentSettings.collectAsStateWithLifecycle()
            VibeSshTheme(settings.themeMode, settings.dynamicColor) {
                ShareScreen(uris = uris, onFinish = ::finish)
                PromptHost(container.prompter)
            }
        }
    }

    private fun sharedUris(intent: Intent): List<Uri> {
        val fromExtras = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        val fromClip = intent.clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } }.orEmpty()
        return (fromExtras + fromClip).distinct()
    }
}
