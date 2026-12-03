package com.agani.syncup.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * A one-line box used with a TV remote, a keyboard, or SyncUp's own phone remote (devices/MyDevices.kt) (user,
 * 3 Dec 2026): Enter does what the on-screen keyboard's Go / Search does, and Up / Down leave the box for the buttons
 * above or the results below — a text box would otherwise keep them (they only move its cursor).
 */
fun Modifier.remoteTextKeys(onEnter: () -> Unit): Modifier = composed {
    val focusManager = LocalFocusManager.current
    onPreviewKeyEvent { e ->
        when (e.key) {
            // Act when Enter is let go (as buttons do), so the next screen doesn't get the rest of the press.
            Key.Enter, Key.NumPadEnter -> {
                if (e.type == KeyEventType.KeyUp) onEnter()
                true
            }
            Key.DirectionDown -> e.type == KeyEventType.KeyDown && focusManager.moveFocus(FocusDirection.Down)
            Key.DirectionUp -> e.type == KeyEventType.KeyDown && focusManager.moveFocus(FocusDirection.Up)
            else -> false
        }
    }
}
