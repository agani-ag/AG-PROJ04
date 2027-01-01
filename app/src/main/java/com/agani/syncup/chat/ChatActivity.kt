package com.agani.syncup.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.agani.syncup.AppLock
import com.agani.syncup.data.AppPrefs
import com.agani.syncup.data.ThemeMode
import com.agani.syncup.ui.theme.AgHubTheme

/**
 * Chat with admin as a screen of the app (code 16). Opened only from the main screen (its entry points and chat
 * pushes go there first), so the app lock always comes first; if the lock falls due while this is on top, it closes
 * and the main screen shows the lock.
 */
class ChatActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val agent = intent.getBooleanExtra(EXTRA_AGENT, false)
        val with = intent.getLongExtra(EXTRA_WITH, 0L).takeIf { it > 0 }
        setContent {
            val mode = AppPrefs(this).themeMode()
            AgHubTheme(darkTheme = mode == ThemeMode.DARK || mode == ThemeMode.BLACK) {
                com.agani.syncup.calls.WithCallStrip { ChatApp(agent = agent, startWith = with, onClose = { finish() }) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (AppLock.pendingLock) finish()  // the main screen shows the lock (it clears pendingLock there)
    }

    override fun onResume() {
        super.onResume()
        ChatEvents.showing = true
    }

    override fun onPause() {
        super.onPause()
        ChatEvents.showing = false
    }

    companion object {
        private const val EXTRA_AGENT = "agent"
        private const val EXTRA_WITH = "with"

        /** [agent]: a support agent (the inbox); [with]: open that person's chat straight away (agents). */
        fun intent(context: Context, agent: Boolean, with: Long? = null): Intent =
            Intent(context, ChatActivity::class.java).putExtra(EXTRA_AGENT, agent).apply { if (with != null) putExtra(EXTRA_WITH, with) }
    }
}
