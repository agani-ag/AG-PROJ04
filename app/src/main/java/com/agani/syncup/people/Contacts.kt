package com.agani.syncup.people

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import com.agani.syncup.MainActivity
import com.agani.syncup.R
import com.agani.syncup.ui.theme.isLight

/**
 * Call · Message · WhatsApp reminders in To-do and Habits (user, 3 Dec 2026). No contacts permission and no call
 * permission: Android's own phone-number picker gives SyncUp just the one number tapped (or the person types it),
 * and the number stays ON THIS PHONE ([ContactNumbers]) — the to-do or habit syncs only the name. Call opens the
 * dialer with the number filled in (they press call), Message the SMS app, WhatsApp a wa.me chat. A tap makes the
 * to-do "In progress" (a habit: "Called · 6:02 pm" today); only Done completes it — "Did you reach Amma?" asks.
 * Keys: "task:<id>" or "habit:<id>". On a TV or a tablet without a phone function, Call and Message are hidden.
 */
object ContactNumbers {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("contact_numbers", Context.MODE_PRIVATE)

    fun get(context: Context, key: String): String? = prefs(context).getString("n:$key", null)

    fun set(context: Context, key: String, number: String?) {
        prefs(context).edit().apply { if (number.isNullOrBlank()) remove("n:$key") else putString("n:$key", number) }.apply()
    }

    /** A habit's tap today (phone only): which button and when. */
    fun habitProgress(context: Context, habitId: String, day: Int): Pair<String, Long>? =
        prefs(context).getString("hp:$habitId:$day", null)?.split('|')?.takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: 0L) }

    fun setHabitProgress(context: Context, habitId: String, day: Int, via: String?) {
        prefs(context).edit().apply {
            if (via == null) remove("hp:$habitId:$day") else putString("hp:$habitId:$day", "$via|${System.currentTimeMillis()}")
        }.apply()
    }

    /** "Did you reach…?" was answered "Not yet" for this tap (so the card stops asking until the next tap). */
    fun answered(context: Context, key: String, progressMs: Long): Boolean = prefs(context).getLong("a:$key", 0L) == progressMs

    fun setAnswered(context: Context, key: String, progressMs: Long) {
        prefs(context).edit().putLong("a:$key", progressMs).apply()
    }
}

object ContactActions {
    const val CALL = "call"
    const val SMS = "sms"
    const val WA = "wa"
    const val CHANNEL = "contact_followup"
    const val ACTION_DONE = "com.agani.syncup.contact.DONE"
    const val ACTION_NOT_YET = "com.agani.syncup.contact.NOT_YET"
    const val ACTION_LATER = "com.agani.syncup.contact.LATER"
    const val ACTION_AGAIN = "com.agani.syncup.contact.AGAIN"

    /** The phone can make calls and send texts (not a TV or a Wi-Fi tablet). */
    fun telephony(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    /** What's typed or picked → a number to dial: 10 digits get +91 (India), like the rest of SyncUp. */
    fun normalize(raw: String): String? {
        val plus = raw.trim().startsWith("+")
        val d = raw.filter { it.isDigit() }
        return when {
            d.length < 6 -> null
            plus -> "+$d"
            d.length == 10 -> "+91$d"
            d.length == 11 && d.startsWith("0") -> "+91${d.drop(1)}"
            d.length == 12 && d.startsWith("91") -> "+$d"
            else -> d
        }
    }

    /** "+91 98765 43210". */
    fun shown(number: String): String =
        if (number.startsWith("+91") && number.length == 13) "+91 ${number.substring(3, 8)} ${number.substring(8)}" else number

    fun viaText(via: String): String = when (via) {
        CALL -> "Call"
        SMS -> "Message"
        WA -> "WhatsApp"
        else -> "Started"
    }

    /** Open the dialer / SMS / WhatsApp for [number]. False when nothing on the phone can. */
    fun launch(context: Context, via: String, number: String): Boolean {
        val intent = when (via) {
            CALL -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            SMS -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
            else -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + number.filter { it.isDigit() }))
        }
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** Android's own picker for ONE phone number (it grants SyncUp just that row — no contacts permission). */
    fun pickIntent(): Intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    /** (name, number) of the picked row. */
    fun readPicked(context: Context, uri: Uri): Pair<String, String>? = runCatching {
        context.contentResolver.query(
            uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getString(0).orEmpty()
            val number = normalize(c.getString(1).orEmpty()) ?: return@use null
            name to number
        }
    }.getOrNull()

    /**
     * A button was tapped (in SyncUp or on a reminder): the to-do / habit is in progress, the app opens, and the
     * notification asks "Did you reach …?" (Done, Not yet, In 15 min).
     */
    fun tapped(context: Context, key: String, via: String): Boolean {
        val ctx = context.applicationContext
        val number = ContactNumbers.get(ctx, key) ?: return false
        val name = record(ctx, key, via) ?: return false
        val opened = launch(context, via, number)
        if (opened) followUp(ctx, key, name, via)
        return opened
    }

    /** In progress (the name, or null when it's gone). */
    private fun record(ctx: Context, key: String, via: String): String? {
        val id = key.substringAfter(':')
        return if (key.startsWith("task:")) {
            com.agani.syncup.calendar.CalendarStore.init(ctx)
            val t = com.agani.syncup.calendar.CalendarStore.task(id) ?: return null
            com.agani.syncup.calendar.CalendarStore.markProgress(id, via)
            com.agani.syncup.calendar.CalendarStore.flush()
            t.contactName.ifBlank { t.title }
        } else {
            com.agani.syncup.wellbeing.Wellbeing.init(ctx)
            val h = com.agani.syncup.wellbeing.Habits.habitFor(id) ?: return null
            ContactNumbers.setHabitProgress(ctx, id, com.agani.syncup.forest.FDays.today(), via)
            com.agani.syncup.wellbeing.Habits.contactName(h)
        }
    }

    fun followUpId(key: String) = 0x7C00000 + (key.hashCode() and 0xFFFFF)

    private fun followUp(ctx: Context, key: String, name: String, via: String) {
        val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(NotificationChannel(CHANNEL, "Did you reach them?", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val id = followUpId(key)
        fun act(action: String) = PendingIntent.getBroadcast(
            ctx, (action + key).hashCode(), Intent(ctx, ContactReceiver::class.java).setAction(action).putExtra("key", key),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            ctx, id, openIntent(ctx, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
        val what = when (via) { CALL -> "the dialer"; SMS -> "Messages"; else -> "WhatsApp" }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle("Did you reach $name?")
            .setContentText("You opened $what at $at.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Done", act(ACTION_DONE))
            .addAction(0, "Not yet", act(ACTION_NOT_YET))
            .addAction(0, "In 15 min", act(ACTION_LATER))
            .build()
        runCatching { mgr.notify(id, n) }
    }

    fun openIntent(ctx: Context, key: String): Intent =
        if (key.startsWith("task:")) Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_CALENDAR, key.substringAfter(':'))
        else Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TOOL, "HABITS")

    /** The buttons on a reminder notification: Call / Message / WhatsApp, straight to [ContactActionActivity]. */
    fun notificationActions(ctx: Context, key: String): List<Pair<String, PendingIntent>> {
        if (ContactNumbers.get(ctx, key) == null) return emptyList()
        val vias = if (telephony(ctx)) listOf(CALL, SMS, WA) else listOf(WA)
        return vias.map { via ->
            viaText(via) to PendingIntent.getActivity(
                ctx, (via + key).hashCode(),
                Intent(ctx, ContactActionActivity::class.java).putExtra("key", key).putExtra("via", via)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

/** A reminder's Call / Message / WhatsApp: marks it in progress, opens the dialer / SMS / WhatsApp, and goes. */
class ContactActionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = intent.getStringExtra("key")
        val via = intent.getStringExtra("via")
        if (key != null && via != null) {
            ContactActions.tapped(this, key, via)
            // The reminder it came from goes (the follow-up asks instead).
            val id = key.substringAfter(':')
            getSystemService(NotificationManager::class.java)?.apply {
                if (key.startsWith("task:")) cancel(com.agani.syncup.calendar.CalendarReminders.notificationId(id))
                else cancel(com.agani.syncup.wellbeing.Habits.notificationIdFor(id))
            }
        }
        finish()
    }
}

/** "Did you reach …?": Done completes it; Not yet leaves it in progress; In 15 min brings the reminder back. */
class ContactReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val id = key.substringAfter(':')
        val ctx = context.applicationContext
        ctx.getSystemService(NotificationManager::class.java)?.cancel(ContactActions.followUpId(key))
        when (intent.action) {
            ContactActions.ACTION_DONE -> if (key.startsWith("task:")) {
                com.agani.syncup.calendar.CalendarStore.init(ctx)
                com.agani.syncup.calendar.CalendarStore.complete(id)
                com.agani.syncup.calendar.CalendarStore.flush()
                if (com.agani.syncup.calendar.CalendarSync.active) com.agani.syncup.sync.SyncPingWorker.enqueue(ctx)
            } else {
                com.agani.syncup.wellbeing.Wellbeing.init(ctx)
                com.agani.syncup.wellbeing.Habits.doneFromNotification(ctx, id)
            }
            ContactActions.ACTION_NOT_YET -> {
                val ms = if (key.startsWith("task:")) {
                    com.agani.syncup.calendar.CalendarStore.init(ctx)
                    com.agani.syncup.calendar.CalendarStore.task(id)?.progressMs ?: 0L
                } else ContactNumbers.habitProgress(ctx, id, com.agani.syncup.forest.FDays.today())?.second ?: 0L
                ContactNumbers.setAnswered(ctx, key, ms)
            }
            ContactActions.ACTION_LATER -> {
                val am = ctx.getSystemService(AlarmManager::class.java) ?: return
                val again = PendingIntent.getBroadcast(
                    ctx, (ContactActions.ACTION_AGAIN + key).hashCode(),
                    Intent(ctx, ContactReceiver::class.java).setAction(ContactActions.ACTION_AGAIN).putExtra("key", key),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 15 * 60_000L, again)
            }
            ContactActions.ACTION_AGAIN -> if (key.startsWith("task:")) {
                com.agani.syncup.calendar.CalendarStore.init(ctx)
                val t = com.agani.syncup.calendar.CalendarStore.task(id) ?: return
                com.agani.syncup.calendar.CalendarReminders.show(ctx, id, t.day, 0)
            } else {
                com.agani.syncup.wellbeing.Wellbeing.init(ctx)
                com.agani.syncup.wellbeing.Habits.remindOne(ctx, id)
            }
        }
    }
}

// ============================================================================ the person on a to-do or habit
/**
 * "Call or message someone": the person (name, number — only on this phone), its three buttons, or Pick contact /
 * Type number. [key] is "task:<id>" / "habit:<id>" (the number is kept under it on Save, by the caller via
 * [ContactNumbers.set]). [name] syncs; [number] doesn't. [onChange] gets (name, number) — both blank = removed.
 */
@Composable
fun ContactPersonEditor(name: String, number: String?, onChange: (String, String?) -> Unit, savedKey: String? = null) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var typing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        ContactActions.readPicked(context, uri)?.let { (n, num) -> onChange(n, num) }
    }
    Column(Modifier.fillMaxWidth()) {
        if (name.isNotBlank()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerLowest).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name, 40)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (number != null) "${ContactActions.shown(number)} · only on this phone" else "No number on this phone — pick it here to call from this one",
                            fontSize = 12.5.sp, color = cs.onSurfaceVariant,
                        )
                    }
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable { onChange("", null) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, "Remove $name", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
                if (savedKey != null && number != null) {
                    Spacer(Modifier.height(10.dp))
                    ContactButtons(savedKey, enabled = true)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PillButton(Icons.Rounded.Contacts, if (name.isBlank()) "Pick contact" else "Pick again", Modifier.weight(1f)) {
                runCatching { picker.launch(ContactActions.pickIntent()) }
            }
            PillButton(Icons.Rounded.Dialpad, "Type number", Modifier.weight(1f), outlined = true) { typing = true }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            Icon(Icons.Rounded.Lock, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "SyncUp never reads your contacts. You pick one number, and it stays on this phone.",
                fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant,
            )
        }
    }
    if (typing) TypeNumberDialog(name, number, onDismiss = { typing = false }) { n, num ->
        typing = false
        onChange(n, num)
    }
}

@Composable
private fun TypeNumberDialog(name: String, number: String?, onDismiss: () -> Unit, onDone: (String, String) -> Unit) {
    var n by remember { mutableStateOf(name) }
    var num by remember { mutableStateOf(number.orEmpty()) }
    val ok = n.isNotBlank() && ContactActions.normalize(num) != null
    com.agani.syncup.ui.theme.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Who to call or message") },
        text = {
            Column {
                OutlinedTextField(n, { n = it.take(40) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    num, { num = it.take(20) }, label = { Text("Mobile number") }, singleLine = true,
                    supportingText = { Text("10 digits get +91") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onDone(n.trim(), ContactActions.normalize(num)!!) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Call · Message · WhatsApp for [key] (greyed with no number on this phone; Call / Message hidden with no phone function). */
@Composable
fun ContactButtons(key: String, enabled: Boolean = true, onTapped: (() -> Unit)? = null) {
    val context = LocalContext.current
    val number = remember(key) { ContactNumbers.get(context, key) }
    val phone = remember { ContactActions.telephony(context) }
    val on = enabled && number != null
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        if (phone) {
            CallChip(Icons.Rounded.Call, "Call", Kind.CALL, on, Modifier.weight(1f)) { ContactActions.tapped(context, key, ContactActions.CALL); onTapped?.invoke() }
            CallChip(Icons.Rounded.Sms, "Message", Kind.SMS, on, Modifier.weight(1f)) { ContactActions.tapped(context, key, ContactActions.SMS); onTapped?.invoke() }
        }
        CallChip(Icons.AutoMirrored.Rounded.Chat, "WhatsApp", Kind.WA, on, Modifier.weight(1f)) { ContactActions.tapped(context, key, ContactActions.WA); onTapped?.invoke() }
    }
}

private enum class Kind { CALL, SMS, WA }

@Composable
private fun CallChip(icon: ImageVector, label: String, kind: Kind, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val light = cs.isLight
    val (bg, fg) = when {
        !enabled -> cs.surfaceContainer to cs.onSurfaceVariant
        kind == Kind.CALL -> com.agani.syncup.music.ToolTint.GREEN.tile to com.agani.syncup.music.ToolTint.GREEN.icon
        kind == Kind.SMS -> com.agani.syncup.music.ToolTint.BLUE.tile to com.agani.syncup.music.ToolTint.BLUE.icon
        else -> (if (light) Color(0xFFDCF8E6) else Color(0xFF0F2A1B)) to (if (light) Color(0xFF128C4B) else Color(0xFF5BE38F))
    }
    Row(
        modifier.height(38.dp).clip(CircleShape).background(bg).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun PillButton(icon: ImageVector?, label: String, modifier: Modifier = Modifier, outlined: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.height(44.dp).clip(CircleShape)
            .background(if (outlined) Color.Transparent else cs.secondaryContainer)
            .then(if (outlined) Modifier.background(cs.surfaceContainerLowest) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (outlined) cs.onSurface else cs.onSecondaryContainer, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (outlined) cs.onSurface else cs.onSecondaryContainer, maxLines = 1)
    }
}

/** A round letter avatar in a soft colour picked from the name. */
@Composable
fun Avatar(name: String, size: Int = 36) {
    val tints = com.agani.syncup.music.ToolTint.entries
    val t = tints[(name.trim().lowercase().hashCode() and 0x7FFFFFFF) % tints.size]
    Box(Modifier.size(size.dp).clip(CircleShape).background(t.tile), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase().ifBlank { "?" }, fontSize = (size * 0.42f).sp, fontWeight = FontWeight.SemiBold, color = t.icon)
    }
}
