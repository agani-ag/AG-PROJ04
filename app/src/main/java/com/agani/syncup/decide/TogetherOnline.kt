package com.agani.syncup.decide

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.devices.MyDevices
import com.agani.syncup.live.Live
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.random.Random

/**
 * Decide, together over the internet (user, 2 Dec 2026): someone makes a room and shares its code (ABC-DEF); everyone
 * who joins plays Coin, Wheel, Number and Yes / No together — the same result, at the same moment — through SyncUp
 * Live ("room:decide-<code>"). The nearby SyncUp Group way still works ([Together]); while in a room, "…for everyone"
 * goes to the room.
 *
 * On the room, one message: {t:"go", id, tool, seed, payload, by, atWall} — [atWall] is the sender's clock plus a
 * short lead, so every phone starts the animation at the same moment (phone clocks are set from the network).
 */
object TogetherOnline {
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LEAD_MS = 1_200L

    /** The room's code (6 letters), or null when not in one. Compose state. */
    var code by mutableStateOf<String?>(null)
        private set
    /** People in the room, this phone included (from "who" every few seconds). */
    var members by mutableIntStateOf(0)
        private set
    /** The Together sheet (create / join / leave) is open. */
    var sheetOpen by mutableStateOf(false)
    /** The name others see with "Arun tossed for everyone". */
    var myName by mutableStateOf("")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var counting: Job? = null
    private var listening = false

    /** In a room and connected: "…for everyone" goes here. */
    val ready: Boolean get() = code != null && Live.state == Live.State.ON

    private val room: String? get() = code?.let { "room:decide-$it" }

    fun shown(c: String = code.orEmpty()) = com.agani.syncup.qr.Qr.syncShown(c)

    fun create(): String {
        val c = (1..6).map { ALPHABET[Random.nextInt(ALPHABET.length)] }.joinToString("")
        join(c)
        return c
    }

    /** False when [typed] isn't a code. */
    fun join(typed: String): Boolean {
        val c = com.agani.syncup.qr.Qr.codeOf(typed).filter { it in ALPHABET }
        if (c.length != 6) return false
        leave()
        code = c
        if (myName.isBlank()) myName = MyDevices.myName()
        listen()
        Live.join("room:decide-$c")
        counting = scope.launch {
            while (code == c) {
                members = (Live.who("room:decide-$c")?.size ?: 0).coerceAtLeast(if (Live.state == Live.State.ON) 1 else 0)
                delay(8_000)
            }
        }
        return true
    }

    fun leave() {
        room?.let { Live.leave(it) }
        counting?.cancel()
        counting = null
        code = null
        members = 0
    }

    /** Send a play to everyone else in the room. The seed and id go as text: the relay is JavaScript, where a
     *  64-bit number loses its low bits — the coin's side (and every result) comes from them, so every phone must
     *  get exactly the same seed (a toss once showed Tails here and Heads there). */
    fun send(id: Long, tool: String, seed: Long, payload: String): Boolean {
        val r = room ?: return false
        return Live.publish(r, JSONObject().put("t", "go").put("id", id.toString()).put("tool", tool).put("seed", seed.toString())
            .put("payload", payload).put("by", myName.ifBlank { "Someone" }).put("atWall", System.currentTimeMillis() + LEAD_MS))
    }

    private fun listen() {
        if (listening) return
        listening = true
        Live.on { m ->
            if (m.room == room && m.data.optString("t") == "go") Together.onOnline(m.data)
        }
    }
}

/**
 * "Together" for Decide: phones nearby (SyncUp Group — [onNearby]) or over the internet with a code
 * ([TogetherOnline]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TogetherSheet(onNearby: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var typed by rememberSaveable { mutableStateOf("") }
    var bad by rememberSaveable { mutableStateOf(false) }
    var showQr by rememberSaveable { mutableStateOf(false) }
    val scan = {
        com.agani.syncup.qr.Qr.scan(context, onCode = { text ->
            val found = com.agani.syncup.qr.Qr.parse(text)
            when {
                found?.first == com.agani.syncup.qr.Qr.DECIDE -> bad = !TogetherOnline.join(found.second)
                found != null -> { TogetherOnline.sheetOpen = false; com.agani.syncup.qr.Qr.open(text) }  // a Share or Pesu QR: there instead
                else -> { typed = text.take(14); bad = !TogetherOnline.join(text) }
            }
        }, onError = { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() })
    }
    val close = { TogetherOnline.sheetOpen = false }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("Decide together", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Everyone sees the same toss, spin, number or answer at the same moment.", fontSize = 13.sp,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            val code = TogetherOnline.code
            if (code != null) {
                Text("Your room", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 18.dp))
                Text(TogetherOnline.shown(), fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        Live.state != Live.State.ON -> "Connecting…"
                        TogetherOnline.members <= 1 -> "Just you so far — share the code"
                        else -> "${TogetherOnline.members} people in the room"
                    },
                    fontSize = 14.sp, color = cs.onSurfaceVariant,
                )
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val text = "Decide with me in SyncUp: type ${TogetherOnline.shown()} in SyncUp's search (or Decide → Toss for everyone → join)"
                        runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share the code")) }
                    }) { Text("Share the code") }
                    OutlinedButton(onClick = { showQr = true }) { Text("QR") }
                    OutlinedButton(onClick = { TogetherOnline.leave() }) { Text("Leave") }
                }
            } else {
                Text("Over the internet, with a code", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 18.dp))
                if (Live.state != Live.State.ON) Text("Connecting to SyncUp Live…", fontSize = 13.sp, color = cs.onSurfaceVariant)
                Button(onClick = { TogetherOnline.create() }, enabled = Live.state == Live.State.ON,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) { Text("Make a room") }
                OutlinedTextField(
                    typed, { typed = it.uppercase().take(14); bad = false }, singleLine = true,
                    label = { Text("Or join with a code") }, placeholder = { Text("SYNC-ABC-DEF") }, isError = bad,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                if (bad) Text("That isn't a 6-letter code.", color = cs.error, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { bad = !TogetherOnline.join(typed) }, enabled = typed.isNotBlank() && Live.state == Live.State.ON,
                        modifier = Modifier.weight(1f)) { Text("Join") }
                    OutlinedButton(onClick = scan, enabled = Live.state == Live.State.ON, modifier = Modifier.weight(1f)) { Text("Scan QR") }
                }
            }
            OutlinedTextField(
                TogetherOnline.myName, { TogetherOnline.myName = it.take(30) }, singleLine = true,
                label = { Text("Your name for the others") }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
            HorizontalDivider(Modifier.padding(vertical = 14.dp))
            // Or with phones in the same room (SyncUp Group, no internet needed).
            Text("Phones nearby", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary)
            OutlinedButton(onClick = { close(); onNearby() }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) {
                Text("Start or join a SyncUp Group")
            }
        }
    }
    val code = TogetherOnline.code
    if (showQr && code != null) com.agani.syncup.qr.QrDialog(
        "Join my room", com.agani.syncup.qr.Qr.DECIDE, code, TogetherOnline.shown(),
        "Scan with SyncUp (Scan a QR code on the main page) or any camera.", onDismiss = { showQr = false },
    )
}
