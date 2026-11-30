package com.ogomez92.vibessh

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ogomez92.vibessh.system.DeepLink
import com.ogomez92.vibessh.ui.navigation.AppRoot
import com.ogomez92.vibessh.ui.navigation.GlobalShortcut
import com.ogomez92.vibessh.ui.navigation.TopLevel
import com.ogomez92.vibessh.ui.theme.VibeSshTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container get() = (application as VibeSshApp).container
    private val deepLinks = Channel<DeepLink>(Channel.BUFFERED)
    private val shortcuts = Channel<GlobalShortcut>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            val settings by container.currentSettings.collectAsStateWithLifecycle()
            VibeSshTheme(settings.themeMode, settings.dynamicColor) {
                AppRoot(container, deepLinks.receiveAsFlow(), shortcuts.receiveAsFlow())
            }
        }
        keepScreenOnWhileConnected()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        DeepLink.parse(intent?.getStringExtra(DeepLink.EXTRA))?.let { deepLinks.trySend(it) }
    }

    private fun keepScreenOnWhileConnected() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(container.currentSettings.map { it.keepScreenOn }, container.sessions.liveCount) { keepOn, live ->
                    keepOn && live > 0
                }.distinctUntilChanged().collect { keepOn ->
                    if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    /** Fallback for app-wide shortcuts when nothing in the UI has keyboard focus. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val shortcut = GlobalShortcut.from(event) ?: return super.onKeyDown(keyCode, event)
        shortcuts.trySend(shortcut)
        return true
    }

    /** Lists shortcuts in Android's keyboard shortcuts helper (Meta+/). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        val ctrlShift = KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON
        fun info(label: String, key: Int, meta: Int = ctrlShift) = KeyboardShortcutInfo(label, key, meta)
        data += KeyboardShortcutGroup(
            "Navigation",
            TopLevel.entries.mapIndexed { i, tab -> info("Open ${tab.label}", KeyEvent.KEYCODE_1 + i) } +
                info("Add a server", KeyEvent.KEYCODE_N),
        )
        data += KeyboardShortcutGroup(
            "Terminal",
            listOf(
                info("Next session", KeyEvent.KEYCODE_TAB, KeyEvent.META_CTRL_ON),
                info("Previous session", KeyEvent.KEYCODE_TAB),
                info("Copy screen", KeyEvent.KEYCODE_C),
                info("Paste", KeyEvent.KEYCODE_V),
                info("Read current line", KeyEvent.KEYCODE_L),
                info("Read screen", KeyEvent.KEYCODE_S),
                info("Repeat last announcement", KeyEvent.KEYCODE_R),
                info("Mute or unmute announcements", KeyEvent.KEYCODE_M),
                info("Review output as text", KeyEvent.KEYCODE_O),
                info("Switch input mode", KeyEvent.KEYCODE_I),
                info("Larger text", KeyEvent.KEYCODE_EQUALS),
                info("Smaller text", KeyEvent.KEYCODE_MINUS),
                info("Reset text size", KeyEvent.KEYCODE_0),
                info("Scroll back one page", KeyEvent.KEYCODE_PAGE_UP, KeyEvent.META_SHIFT_ON),
                info("Scroll forward one page", KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.META_SHIFT_ON),
                info("Browse files", KeyEvent.KEYCODE_F),
                info("Disconnect", KeyEvent.KEYCODE_W),
            ),
        )
        data += KeyboardShortcutGroup(
            "Files",
            listOf(
                info("Parent folder", KeyEvent.KEYCODE_DEL, 0),
                info("Rename", KeyEvent.KEYCODE_F2, 0),
                info("Delete", KeyEvent.KEYCODE_FORWARD_DEL, 0),
            ),
        )
    }
}
