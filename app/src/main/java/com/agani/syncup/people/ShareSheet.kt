package com.agani.syncup.people

import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.music.ToolTint
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * "Share with…" (user, 3 Dec 2026; mockup Sharing 1–2): the same sheet for a Calendar / To-do list ("tasklist") and a
 * Shopping list ("shoplist"). Groups and connections, each with a role — Busy only (calendars), Viewer, Editor — and
 * inside a group one person's own role ("Karthik: Editor"). Save sends the whole set; nothing shared = stop sharing
 * (the list comes back to being mine only).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(kind: String, listId: String, listName: String, listData: JSONObject?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existing = remember { People.spaceFor(kind, listId)?.shares.orEmpty() }
    var shares by remember { mutableStateOf(existing) }
    var roleFor by remember { mutableStateOf<Target?>(null) }
    var saving by remember { mutableStateOf(false) }
    val roles = if (kind == "tasklist") listOf("busy", "view", "edit") else listOf("view", "edit")

    fun roleOf(t: Target): String? = shares.firstOrNull { it.group == t.group && it.account == t.account && it.via == t.via }?.role
    fun setRole(t: Target, role: String?) {
        shares = shares.filterNot { it.group == t.group && it.account == t.account && it.via == t.via } +
            listOfNotNull(role?.let { ShareDto(t.group, t.account, t.via, it) })
        // A group taken off takes its people's own roles with it.
        if (t.group != null && role == null) shares = shares.filterNot { it.via == t.group }
    }

    com.agani.syncup.ui.theme.ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            Text("Share “$listName”", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp))
            Text("Anyone you add sees it straight away.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
            if (People.groups.isEmpty() && People.connections.isEmpty()) {
                Text(
                    "Connect with someone or make a group in Settings → People first.", fontSize = 14.sp, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp, 16.dp),
                )
            }
            if (People.groups.isNotEmpty()) SubLabel("Groups")
            People.groups.forEach { g ->
                val t = Target(group = g.id)
                val own = shares.filter { it.via == g.id }
                val sub = buildString {
                    append("${g.members.orEmpty().size} people")
                    own.forEach { o -> append(" · ${People.nameOf(o.account ?: 0)}: ${Spaces.roleLabel(o.role)}") }
                }
                TargetRow({ GroupTile(g, 30) }, g.name, sub, roleOf(t)) { roleFor = t }
            }
            if (People.connections.isNotEmpty()) SubLabel("Connections")
            People.connections.forEach { c ->
                val t = Target(account = c.account)
                val through = People.groupsWith(c.account).filter { g -> roleOf(Target(group = g.id)) != null }
                TargetRow({ Avatar(c.name, 30) }, c.name, if (through.isNotEmpty()) "Also through ${through.first().name}" else c.label.takeIf { it.isNotBlank() }, roleOf(t)) { roleFor = t }
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(48.dp).clip(CircleShape).background(cs.primary)
                    .clickable(enabled = !saving) {
                        saving = true
                        scope.launch {
                            val err = People.share(context, kind, listId, listName, listData, shares)
                            saving = false
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show() else {
                                Toast.makeText(context, if (shares.isEmpty()) "Not shared any more" else "Shared", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Text(if (saving) "Saving…" else "Done", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = cs.onPrimary) }
        }
    }

    roleFor?.let { t ->
        RoleSheet(
            kind = kind, roles = roles, target = t, current = roleOf(t),
            groupRole = t.via?.let { roleOf(Target(group = it)) },
            members = t.group?.let { gid -> People.group(gid)?.members.orEmpty().filter { it.account != People.myId } }.orEmpty(),
            memberRole = { aid -> roleOf(Target(account = aid, via = t.group)) },
            onMember = { aid, role -> setRole(Target(account = aid, via = t.group), role) },
            onPick = { role -> setRole(t, role) },
            onDismiss = { roleFor = null },
        )
    }
}

/** Who a role is for: a group, a connection, or (via) one person inside a group's share. */
data class Target(val group: Long? = null, val account: Long? = null, val via: Long? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoleSheet(
    kind: String, roles: List<String>, target: Target, current: String?, groupRole: String?,
    members: List<MemberDto>, memberRole: (Long) -> String?, onMember: (Long, String?) -> Unit,
    onPick: (String?) -> Unit, onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val name = target.group?.let { People.group(it)?.name } ?: People.nameOf(target.account ?: 0)
    var picked by remember { mutableStateOf(current) }
    var personFor by remember { mutableStateOf<MemberDto?>(null) }
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(name, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))
            roles.forEach { r ->
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth().clickable { picked = r; onPick(r); if (target.group == null) onDismiss() }.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    RadioButton(selected = picked == r, onClick = { picked = r; onPick(r); if (target.group == null) onDismiss() })
                    Column(Modifier.weight(1f).padding(top = 10.dp)) {
                        RoleChip(r)
                        Text(roleHelp(r), fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (current != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(null); onDismiss() }.padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Rounded.Close, null, tint = cs.error)
                    Spacer(Modifier.width(14.dp))
                    Text("Stop sharing with $name", fontSize = 15.sp, color = cs.error)
                }
            }
            if (target.group != null && picked != null && members.isNotEmpty()) {
                SubLabel("One person's own role")
                members.forEach { m ->
                    val own = memberRole(m.account)
                    TargetRow({ Avatar(m.name, 30) }, m.name, if (own == null) "Same as $name" else "Just for them", own ?: picked) { personFor = m }
                }
                Text(
                    "$name is set to ${Spaces.roleLabel(picked ?: "view")}. A person's own role counts only inside $name.",
                    fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            if (target.via != null && groupRole != null) {
                Text("Their group is set to ${Spaces.roleLabel(groupRole)}.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp, 8.dp))
            }
        }
    }
    personFor?.let { m ->
        com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = { personFor = null }, containerColor = cs.surfaceContainerLowest) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text("${m.name} in $name", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))
                (listOf<String?>(null) + roles + "none").forEach { r ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onMember(m.account, r); personFor = null }.padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        RadioButton(selected = memberRole(m.account) == r, onClick = { onMember(m.account, r); personFor = null })
                        Text(
                            when (r) {
                                null -> "Same as $name"
                                "none" -> "Not shared with ${m.name}"
                                else -> Spaces.roleLabel(r)
                            },
                            fontSize = 15.sp, color = cs.onSurface,
                        )
                    }
                }
            }
        }
    }
}

internal fun roleHelp(role: String): String = when (role) {
    "busy" -> "Sees “Busy 6–7 pm”, never titles or notes. Calendars only."
    "view" -> "Sees everything in this list. Can't change anything."
    "edit" -> "Adds, edits and ticks things, like you."
    "dates" -> "Period days and predictions only — no flow, symptoms or notes."
    "all" -> "Everything in the diary. They can only read it."
    else -> ""
}

@Composable
fun RoleChip(role: String?, text: String? = null) {
    val (tint, icon) = when (role) {
        "edit" -> ToolTint.GREEN to Icons.Rounded.Edit
        "view", "all" -> ToolTint.BLUE to Icons.Rounded.Visibility
        "busy", "dates" -> ToolTint.SLATE to Icons.Rounded.Schedule
        "owner" -> ToolTint.AMBER to null
        else -> null to null
    }
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(13.dp)).background(tint?.tile ?: cs.surfaceContainer).padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, tint = tint!!.icon, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text ?: if (role == null) "Add" else Spaces.roleLabel(role), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tint?.icon ?: cs.onSurfaceVariant)
    }
}

@Composable
internal fun SubLabel(text: String) {
    Text(
        text, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
internal fun TargetRow(left: @Composable () -> Unit, title: String, sub: String?, role: String?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        left()
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = cs.onSurface)
            if (!sub.isNullOrBlank()) Text(sub, fontSize = 12.5.sp, color = cs.onSurfaceVariant, maxLines = 2)
        }
        RoleChip(role)
    }
}
