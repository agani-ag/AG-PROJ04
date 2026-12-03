package com.agani.syncup.calendar

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AssignmentInd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.music.ToolTint
import com.agani.syncup.people.AssignmentDto
import com.agani.syncup.people.Avatar
import com.agani.syncup.people.ContactActions
import com.agani.syncup.people.ContactButtons
import com.agani.syncup.people.ContactNumbers
import com.agani.syncup.people.People
import com.agani.syncup.people.Spaces
import kotlinx.coroutines.launch

/*
 * People in Calendar & To-do (user, 3 Dec 2026; mockup sections 3–5): lists others share with me sit among mine with
 * their owner's name; "Busy only" ones are striped with no title; Viewer ones open read-only; to-dos given to me sit
 * on top of To-do ("Given to you"), and ones waiting for me ("Ask me first") above them; "Did you reach …?" asks
 * after a Call / Message / WhatsApp tap.
 */

/** A list's chip name: mine as it is; someone else's with their name ("Priya · Personal"). */
internal fun listLabel(l: TaskList): String {
    val sp = Spaces.spaceOf(l.id) ?: return l.name
    val who = Spaces.info[sp]?.ownerName.orEmpty()
    return if (who.isBlank()) l.name else "$who · ${l.name}"
}

/** Can tick, edit or delete it here (mine, or Editor on a shared list). */
internal fun canChange(t: Task): Boolean = !t.busy && Spaces.canEdit(t.id)

/** Stripes behind a "Busy only" to-do (no title, just the time). */
internal fun Modifier.busyStripes(color: Color): Modifier = drawBehind {
    val step = 16.dp.toPx()
    val w = 8.dp.toPx()
    var x = -size.height
    while (x < size.width) {
        drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), w)
        x += step
    }
}

/** Small pills under a to-do's title: who gave it, who I gave it to and how far they are, a call in progress. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskPeoplePills(t: Task) {
    val pills = buildList {
        if (t.given) add(Pill("From ${t.fromName}", ToolTint.BLUE))
        if (t.given && t.fromGroup.isNotBlank()) add(Pill(t.fromGroup, ToolTint.SLATE))
        if (t.assigned) {
            val a = People.given(t.assignId)
            add(
                when {
                    a == null -> Pill("Given to ${t.assignName}", ToolTint.SLATE)
                    a.doneMs > 0 -> Pill("Done by ${a.toName} ✓", ToolTint.GREEN)
                    a.state == "declined" -> Pill("${a.toName} said no", ToolTint.RED)
                    a.state == "waiting" -> Pill("Waiting for ${a.toName}", ToolTint.AMBER)
                    a.progressMs > 0 -> Pill("${a.toName} · in progress", ToolTint.AMBER)
                    else -> Pill("In ${a.toName}'s To-do", ToolTint.SLATE)
                },
            )
        }
        if (t.inProgress && !t.assigned) add(Pill("${ContactActions.viaText(t.progressVia)} · ${clock(t.progressMs)}", ToolTint.AMBER))
        Spaces.spaceOf(t.id)?.let { sp -> Spaces.info[sp]?.let { if (!it.canEdit) add(Pill(it.roleText, ToolTint.SLATE)) } }
    }
    if (pills.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
        pills.forEach { p ->
            Text(
                p.text, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = p.tint.icon, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(p.tint.tile).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

private class Pill(val text: String, val tint: ToolTint)

internal fun clock(ms: Long): String = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms))

// ============================================================================ the top of To-do
/**
 * What waits on top of To-do: to-dos waiting for my yes (Ask me first), then "Did you reach …?" for a call in
 * progress. Each is a card with its buttons.
 */
@Composable
internal fun PeopleTodoTop(onOpen: (Task) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val version = CalendarStore.version
    val waiting = People.waiting
    val asking = remember(version) {
        val day = System.currentTimeMillis() - 24 * 3_600_000L
        CalendarStore.tasks.filter { it.inProgress && it.contactName.isNotBlank() && it.progressMs > day && it.progressVia in setOf("call", "sms", "wa") }
    }
    var answered by remember { mutableStateOf(setOf<String>()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        waiting.forEach { a ->
            AskCard(
                title = "${a.byName} gave you a to-do",
                text = listOfNotNull(a.title, a.groupName.takeIf { it.isNotBlank() }).joinToString(" · ") +
                    "\nYou asked to check " + (if (People.me?.autoAccept == false) "to-dos first." else "${a.byName}'s to-dos first."),
                yes = "Accept", no = "Decline",
                onYes = { scope.launch { People.answerAssignment(context, a.id, true)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } } },
                onNo = { scope.launch { People.answerAssignment(context, a.id, false)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } } },
            )
        }
        asking.filter { "task:${it.id}" !in answered && !ContactNumbers.answered(context, "task:${it.id}", it.progressMs) }.forEach { t ->
            val what = when (t.progressVia) { "call" -> "the dialer"; "sms" -> "Messages"; else -> "WhatsApp" }
            AskCard(
                title = "Did you reach ${t.contactName}?",
                text = "You opened $what from SyncUp at ${clock(t.progressMs)}.",
                yes = "Done", no = "Not yet",
                onYes = { CalendarStore.complete(t.id) },
                onNo = {
                    ContactNumbers.setAnswered(context, "task:${t.id}", t.progressMs)
                    answered = answered + "task:${t.id}"
                },
            )
        }
    }
}

@Composable
internal fun AskCard(title: String, text: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surfaceContainerLowest)
            .border(2.dp, ToolTint.AMBER.icon, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.height(38.dp).clip(CircleShape).background(indigo()).clickable(onClick = onYes).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text(yes, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = onIndigo())
            }
            Box(
                Modifier.height(38.dp).clip(CircleShape).border(1.dp, cs.outlineVariant, CircleShape).clickable(onClick = onNo).padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text(no, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.onSurface) }
        }
    }
}

// ============================================================================ a shared to-do I can only view
/** Someone else's to-do I can see but not change (Viewer / Busy only): its details, and a reminder of my own. */
@Composable
internal fun ReadOnlyTask(t: Task, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sp = Spaces.spaceOf(t.id)?.let { Spaces.info[it] }
    var remind by remember { mutableStateOf(CalendarStore.remindsHere(t.id)) }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp)) {
            BarIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onClose)
            Text(
                if (t.busy) "Busy" else t.title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.secondaryContainer).padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Rounded.Lock, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    (if (t.busy) "Busy only. " else "View only. ") + "Shared by ${sp?.ownerName ?: "someone"}" +
                        (sp?.groups?.firstOrNull()?.let { g -> People.group(g)?.name }?.let { " through $it" } ?: "") + ".",
                    fontSize = 13.5.sp, lineHeight = 19.sp, color = cs.onSecondaryContainer,
                )
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerLowest)) {
                if (t.hasDate) InfoLine(Icons.Rounded.Schedule, t.whenText(), null)
                if (!t.busy && t.notes.isNotBlank()) InfoLine(Icons.AutoMirrored.Rounded.Notes, t.notes, null)
                if (!t.busy && t.hasDate) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { remind = !remind; CalendarStore.setRemindHere(t.id, remind) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Icon(Icons.Rounded.Notifications, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (t.reminders.isEmpty()) "Remind me at the time" else "Remind me " + Reminders.short(t, t.reminders.min()).lowercase(), fontSize = 15.sp, color = cs.onSurface)
                            Text("Your own reminder, only on your phone", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                        }
                        Switch(remind, { remind = it; CalendarStore.setRemindHere(t.id, it) })
                    }
                }
                val l = CalendarStore.list(t.listId)
                InfoLine(null, l.name, "${sp?.ownerName ?: ""}'s list".trimStart('\''), dot = listColor(l))
            }
            Text(
                if (t.busy) "Only the time is shared — never the title or notes." else "You can't edit, tick or delete this. Your own reminder is allowed.",
                fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 12.dp),
            )
            if (sp != null && !sp.mine) {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                TextButton(onClick = {
                    scope.launch {
                        People.leaveSpace(context, sp.id)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } ?: run {
                            CalendarSync.syncNow()
                            onClose()
                        }
                    }
                }, modifier = Modifier.padding(top = 8.dp)) { Text("Leave this shared list", color = cs.error) }
            }
        }
    }
}

@Composable
private fun InfoLine(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String, sub: String?, dot: Color? = null) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
        when {
            icon != null -> Icon(icon, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
            dot != null -> Box(Modifier.padding(4.dp).size(14.dp).clip(CircleShape).background(dot))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(text, fontSize = 15.sp, color = cs.onSurface)
            if (sub != null) Text(sub, fontSize = 12.5.sp, color = cs.onSurfaceVariant)
        }
    }
}

// ============================================================================ assigning
/** Who a to-do goes to: an account, and the group it's given through (null = as a connection). */
internal data class AssignTo(val account: Long, val name: String, val group: Long?)

/** "Assign to": my connections, then each group's members, with who takes it straight away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssignSheet(current: AssignTo?, onPick: (AssignTo?) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val people = remember(People.version) { People.assignables() }
    val asks = People.asksFirstMe
    com.agani.syncup.ui.theme.ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            Text("Assign to", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp))
            Text("Your connections and anyone in your groups.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 6.dp))
            if (people.isEmpty()) {
                Text(
                    "Connect with someone or make a group in Settings → People first.", fontSize = 14.sp, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            }
            var lastGroup: Long? = -1
            people.forEach { p ->
                val g = p.group?.id
                if (g != lastGroup) {
                    lastGroup = g
                    Text(
                        p.group?.name ?: "Connections", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                val on = current != null && current.account == p.account && current.group == g
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(AssignTo(p.account, p.name, g)) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Avatar(p.name, 32)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontSize = 15.sp, color = cs.onSurface)
                        Text(if (p.account in asks) "Asks first" else "Auto-accepts", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                    }
                    RadioButton(selected = on, onClick = { onPick(AssignTo(p.account, p.name, g)) })
                }
            }
            if (current != null) {
                TextButton(onClick = { onPick(null) }, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) { Text("Don't assign", color = cs.error) }
            }
        }
    }
}

/** The giver's view of a to-do they gave: Given → in their To-do → In progress → Done. */
@Composable
internal fun AssignProgress(a: AssignmentDto) {
    val cs = MaterialTheme.colorScheme
    data class Step(val title: String, val sub: String, val state: Int) // 2 done, 1 now, 0 not yet
    val steps = listOf(
        Step("Given to ${a.toName}", fullTime(a.createdMs), 2),
        when (a.state) {
            "waiting" -> Step("Waiting for ${a.toName} to accept", "They asked to check first", 1)
            "declined" -> Step("${a.toName} said no", "Or took it off their To-do", 1)
            else -> Step("In their To-do", (if (a.auto) "Auto-accepted · " else "Accepted · ") + fullTime(a.acceptedMs), 2)
        },
        Step("In progress", if (a.progressMs > 0) "${ContactActions.viaText(a.progressVia)} · ${fullTime(a.progressMs)}" else "Not started yet",
            if (a.doneMs > 0 || a.progressMs > 0) (if (a.doneMs > 0) 2 else 1) else 0),
        Step(if (a.doneMs > 0) "Done by ${a.toName} ✓" else "Done", if (a.doneMs > 0) fullTime(a.doneMs) else "Waiting for ${a.toName}", if (a.doneMs > 0) 2 else 0),
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerLowest).padding(16.dp)) {
        steps.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(bottom = if (i == steps.lastIndex) 0.dp else 14.dp)) {
                val (bg, fg) = when (s.state) {
                    2 -> ToolTint.GREEN.icon to cs.surfaceContainerLowest
                    1 -> ToolTint.AMBER.icon to cs.surfaceContainerLowest
                    else -> cs.surfaceContainer to cs.onSurfaceVariant
                }
                Box(Modifier.size(24.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                    Icon(if (s.state == 1) Icons.Rounded.Schedule else Icons.Rounded.Check, null, tint = fg, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(s.title, fontSize = 14.5.sp, color = cs.onSurface)
                    Text(s.sub, fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

private fun fullTime(ms: Long): String = if (ms <= 0) "" else
    java.text.SimpleDateFormat("EEE d MMM, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(ms))

/** The "Assign to" row in the editor: who, and what happens next. */
@Composable
internal fun AssignLine(to: AssignTo?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(Icons.Rounded.AssignmentInd, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Assign to", fontSize = 15.sp, color = cs.onSurface)
            Text(
                when {
                    to == null -> "Give it to a connection or someone in your groups"
                    to.account in People.asksFirstMe -> "${to.name} · waits for their yes"
                    else -> "${to.name} · added to their To-do straight away"
                },
                fontSize = 12.5.sp, color = cs.onSurfaceVariant,
            )
        }
        if (to != null) Avatar(to.name, 28)
    }
}

/** Call · Message · WhatsApp on a to-do row (when it has a person). */
@Composable
internal fun TaskCallButtons(t: Task) {
    if (t.contactName.isBlank() || t.done || !canChange(t)) return
    Box(Modifier.padding(top = 10.dp)) { ContactButtons("task:${t.id}") }
}
