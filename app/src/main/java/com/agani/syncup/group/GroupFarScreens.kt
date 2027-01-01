package com.agani.syncup.group

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.music.ToolTile
import com.agani.syncup.music.ToolTint
import com.agani.syncup.music.tintButton
import com.agani.syncup.qr.Qr
import com.agani.syncup.qr.QrImage
import com.agani.syncup.quickshare.QuickShare
import com.agani.syncup.quickshare.Radios
import com.agani.syncup.quickshare.RadiosDialog
import com.agani.syncup.ui.theme.AlertDialog
import com.agani.syncup.ui.theme.CardShape
import com.agani.syncup.ui.theme.ModalBottomSheet
import com.agani.syncup.ui.theme.PillTabs
import com.agani.syncup.ui.theme.appCard
import com.agani.syncup.ui.theme.dialogSurface
import com.agani.syncup.walkie.TalkMode
import org.json.JSONObject

// A group over the internet or the same Wi-Fi (user, 1 Jan 2027): who it's for when it starts, the host's invite
// (QR, code, link), and joining with a code.

/** Who a new group is for — the last pick is kept. */
internal object WhereStore {
    private fun prefs(c: Context) = c.getSharedPreferences("group", Context.MODE_PRIVATE)
    fun far(c: Context): Boolean = prefs(c).getBoolean("start_far", false)
    fun set(c: Context, far: Boolean) = prefs(c).edit().putBoolean("start_far", far).apply()
}

/** "Who's joining?" in the start dialogs: phones nearby, or people anywhere. */
@Composable
fun WherePick(far: Boolean, onPick: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth()) {
        Text("Who's joining?", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        PillTabs(listOf("Nearby", "From anywhere"), if (far) 1 else 0, { WhereStore.set(context, it == 1); onPick(it == 1) })
        Text(
            if (far) "You get a code to send. People join over the internet; on your Wi-Fi it goes straight between the phones."
            else "Phones around you, over Bluetooth and Wi-Fi. No internet needed. You can still invite people from anywhere later.",
            fontSize = 12.5.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
    }
}

/**
 * Nearby permission, then Bluetooth / Wi-Fi on, then the action — its dialogs show where this is called. Only a group
 * for phones nearby needs it.
 */
@Composable
internal fun rememberNearbyReady(what: String): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var radios by remember { mutableStateOf<(() -> Unit)?>(null) }
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = after
        after = null
        if (QuickShare.missingPermissions(receiving = false).isEmpty()) next?.invoke()
        else Toast.makeText(context, "$what needs the Nearby devices permission to find other phones.", Toast.LENGTH_LONG).show()
    }
    radios?.let { pending ->
        RadiosDialog(receiving = false, onReady = { radios = null; pending() }, onCancel = { radios = null })
    }
    return { action ->
        val next = { if (Radios.missing(context).isEmpty()) action() else radios = action }
        val missing = QuickShare.missingPermissions(receiving = false)
        if (missing.isEmpty()) next() else {
            after = next
            permissions.launch(missing.toTypedArray())
        }
    }
}

// ============================================================================ joining
/** "Join with a code": under the ways to start or find a group. */
@Composable
fun JoinByCodeCard(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().appCard(CardShape)) {
        FarRow(Icons.Rounded.Language, GroupTint, "Join with a code", "A group from anywhere, over the internet") { open = true }
    }
    if (open) JoinByCodeDialog { open = false }
}

/** Start a group to talk or to share files, or join one with a code (Walkie Talkie → Groups, SyncUp Share). */
@Composable
internal fun StartOrJoinCard(mode: GroupMode, modifier: Modifier = Modifier) {
    var starting by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().appCard(CardShape)) {
        FarRow(
            Icons.Rounded.Groups, GroupTint,
            if (mode == GroupMode.WALKIE) "Start a group to talk" else "Share with a group",
            "Up to ${GroupLink.MAX_PHONES} phones, nearby or from anywhere",
        ) { starting = true }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        FarRow(Icons.Rounded.Language, ToolTint.BLUE, "Join a group with a code", "The host sends you the code, a link or a QR") { joining = true }
    }
    if (starting) GroupStartDialog(mode) { starting = false }
    if (joining) JoinByCodeDialog { joining = false }
}

@Composable
private fun FarRow(icon: ImageVector, tint: ToolTint, title: String, line: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        ToolTile(icon, tint, 42.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(line, fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
    }
}

@Composable
fun JoinByCodeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    fun join(text: String) {
        val code = Qr.parse(text)?.takeIf { it.first == Qr.GROUP }?.second ?: text
        if (GroupLink.joinFar(code)) onDismiss() else wrong = true
    }
    AlertDialog(
        containerColor = cs.dialogSurface,
        onDismissRequest = onDismiss,
        title = { Text("Join a group") },
        text = {
            Column {
                Text("Type the code the host sent you, or scan their QR.", fontSize = 13.5.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant)
                com.agani.syncup.ui.CodeInput(
                    typed, { typed = it; wrong = false }, 6, Modifier.padding(top = 14.dp),
                    error = if (wrong) "That isn't a group's code." else null, autoFocus = true, onDone = { join(typed) },
                )
                TextButton(onClick = { Qr.scan(context, onCode = { join(it) }, onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }) }) {
                    Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan QR")
                }
            }
        },
        confirmButton = { TextButton(onClick = { join(typed) }, enabled = typed.length == 6) { Text("Join") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ============================================================================ inviting (the host)
/** The host's invite: the group's QR, code and link. Opening it lets people in from anywhere until the group ends. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInviteSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var toTalk by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { GroupLink.inviteFar() }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLowest,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Invite from anywhere", fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(
                "${GroupLink.groupName} · ${GroupLink.people.size} of ${GroupLink.MAX_PHONES} phones",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
            )
            val code = NetLink.code
            when {
                NetLink.state == FarState.TROUBLE -> {
                    Text(
                        NetLink.trouble, fontSize = 14.5.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 28.dp, start = 12.dp, end = 12.dp),
                    )
                    Text("Phones nearby can still join.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    OutlinedButton(onClick = { NetLink.retryNow() }, modifier = Modifier.padding(top = 16.dp).height(46.dp)) { Text("Try again") }
                }
                code == null || NetLink.state != FarState.ON -> {
                    CircularProgressIndicator(Modifier.padding(top = 40.dp).size(32.dp), strokeWidth = 3.dp, color = GroupTint.icon, trackColor = cs.outlineVariant)
                    Text("Getting the group's code…", fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 20.dp))
                }
                else -> {
                    val link = remember(code) { Qr.link(Qr.GROUP, code) }
                    val message = "Join my SyncUp group “${GroupLink.groupName}”: $link (code ${Qr.syncShown(code)})"
                    QrImage(link, 190.dp, Modifier.padding(top = 18.dp))
                    com.agani.syncup.ui.CodeShown(code, Modifier.padding(top = 14.dp))
                    Text("They scan this, open the link, or type the code in SyncUp's search.", fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 16.dp).fillMaxWidth()) {
                        OutlinedButton(onClick = { toTalk = message }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Rounded.ChatBubble, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Send in Talk")
                        }
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message), "Invite"))
                                }
                            },
                            colors = tintButton(GroupTint), modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Share link")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("New people can join", fontSize = 15.sp)
                            Text(
                                if (NetLink.inviting) "You still tap Accept for each person." else "The code doesn't let anyone new in. People already here stay.",
                                fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(checked = NetLink.inviting, onCheckedChange = { NetLink.inviting = it })
                    }
                    Text(
                        "Phones on your Wi-Fi connect straight to yours. Everyone else uses the internet, so songs, videos and files count as mobile data when they aren't on Wi-Fi.",
                        fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp).fillMaxWidth(),
                    )
                }
            }
        }
    }
    toTalk?.let { text -> com.agani.syncup.pesu.TalkShareSheet(com.agani.syncup.pesu.TalkSharePayload(text = text), onDismiss = { toTalk = null }) }
}

// ============================================================================ starting with talk or files
/** Start a group to talk or to share files (music and video start on their own pages, which pick the songs / video). */
@Composable
internal fun GroupStartDialog(mode: GroupMode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ready = rememberNearbyReady("A group")
    var name by remember { mutableStateOf("${GroupLink.myName}'s group") }
    var far by remember { mutableStateOf(WhereStore.far(context)) }
    var talk by remember { mutableStateOf(TalkMode.HOLD) }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.dialogSurface,
        onDismissRequest = onDismiss,
        title = { Text(if (mode == GroupMode.WALKIE) "Start talking" else "Start sharing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, singleLine = true, label = { Text("Group name") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                WherePick(far, { far = it }, Modifier.padding(top = 14.dp))
                if (mode == GroupMode.WALKIE) {
                    Text("How do you talk?", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp))
                    PillTabs(listOf("Hold to talk", "Open talk"), talk.ordinal, { talk = TalkMode.entries[it] })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val start = {
                    val options = if (mode == GroupMode.WALKIE) JSONObject().put("talk", talk.key) else JSONObject()
                    if (GroupLink.startGroup(name, mode, nearbyToo = !far, far = far, options = options)) {
                        if (far) GroupLink.inviteWanted = true
                        GroupLink.requestOpen()
                    }
                    onDismiss()
                }
                if (far) start() else ready(start)
            }) { Text("Start") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
