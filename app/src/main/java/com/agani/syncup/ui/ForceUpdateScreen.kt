package com.agani.syncup.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Blocking screen shown when the installed version is below `min_supported_version`. */
@Composable
fun ForceUpdateScreen() {
    val context = LocalContext.current
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NoticeIcon(Icons.Rounded.SystemUpdate)
            Text(
                "Update required",
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                "A newer version of SyncUp is required to continue. Please update from the Play Store.",
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
            Button(
                onClick = { openPlayStore(context) },
                modifier = Modifier
                    .padding(top = 28.dp)
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .height(48.dp),
            ) {
                Text("Update", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Opens this app's Play Store listing; falls back to the web listing if the Play app is absent. */
private fun openPlayStore(context: android.content.Context) {
    val pkg = context.packageName
    runCatching { context.startActivity(playStoreIntent(context, pkg)) }
        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))) } }
}

/**
 * An app's listing in the Google Play Store app itself (user, 3 Dec 2026): on Samsung and other brands a plain
 * market:// link asks "Galaxy Store or Play Store?" — SyncUp is on Google Play, so it goes straight there.
 * Without the Play Store app: the plain link (whatever store the phone has).
 */
fun playStoreIntent(context: android.content.Context, pkg: String): Intent {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
    val play = Intent(market).setPackage(PLAY_STORE)
    return if (play.resolveActivity(context.packageManager) != null) play else market
}

private const val PLAY_STORE = "com.android.vending"
