package com.agani.syncup.people

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AssignmentInd
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.music.ToolTint
import com.agani.syncup.qr.Qr
import com.agani.syncup.ui.theme.PillTabs
import com.agani.syncup.wellbeing.BigButton
import com.agani.syncup.wellbeing.Hint
import com.agani.syncup.wellbeing.Lab
import com.agani.syncup.wellbeing.WCard
import com.agani.syncup.wellbeing.WellPage
import kotlinx.coroutines.launch

// ============================================================================ groups' look
/** A group's icon (the names the server keeps). */
fun groupIcon(name: String): ImageVector = when (name) {
    "ball" -> Icons.Rounded.SportsSoccer
    "plane" -> Icons.Rounded.Flight
    "brief" -> Icons.Rounded.Work
    "heart" -> Icons.Rounded.Favorite
    "star" -> Icons.Rounded.Star
    "people" -> Icons.Rounded.Groups
    "school" -> Icons.Rounded.School
    "music" -> Icons.Rounded.MusicNote
    "food" -> Icons.Rounded.Restaurant
    else -> Icons.Rounded.Home
}

/** A group's colour. */
fun groupTint(name: String): ToolTint = when (name) {
    "rose" -> ToolTint.ROSE
    "violet" -> ToolTint.VIOLET
    "blue" -> ToolTint.BLUE
    "sky" -> ToolTint.SKY
    "green" -> ToolTint.GREEN
    "slate" -> ToolTint.SLATE
    "amber" -> ToolTint.AMBER
    "pink" -> ToolTint.PINK
    "indigo" -> ToolTint.INDIGO
    else -> ToolTint.ORANGE
}

val GROUP_ICONS = listOf("home", "ball", "plane", "brief", "heart", "star", "people", "school", "music", "food")
val GROUP_COLOURS = listOf("orange", "rose", "violet", "blue", "sky", "green", "slate", "amber", "pink", "indigo")

@Composable
fun GroupTile(g: GroupDto, size: Int = 44) = GroupTileOf(g.icon, g.colour, size)

@Composable
fun GroupTileOf(icon: String, colour: String, size: Int = 44) {
    val t = groupTint(colour)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.34f).dp)).background(t.tile), contentAlignment = Alignment.Center) {
        Icon(groupIcon(icon), null, tint = t.icon, modifier = Modifier.size((size * 0.52f).dp))
    }
}

// ============================================================================ the page
private sealed interface Route {
    data class Home(val tab: Int) : Route
    data class Group(val id: Long) : Route
    data class Person(val account: Long) : Route
    data class Invite(val group: Long) : Route
    data class Ledger(val group: Long?, val connection: Long?) : Route
    data class Chat(val group: Long) : Route
    data object Settings : Route
}

/**
 * Settings → People (user, 3 Dec 2026; mockup section 1): Connections · Groups · Requests, each group's and each
 * connection's page, invitations, Ask to see, People settings and the ledgers. [start]: "requests", "group:<id>",
 * "person:<account>", "ledger:g<id>" / "ledger:c<id>" (from a notification).
 */
@Composable
fun PeopleScreen(signedIn: Boolean, onBack: () -> Unit, onSignIn: () -> Unit, start: String? = null, onStartUsed: () -> Unit = {}) {
    val context = LocalContext.current
    remember { People.init(context) }
    var stack by remember { mutableStateOf(listOf<Route>(Route.Home(0))) }
    fun go(r: Route) { stack = stack + r }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) else onBack() }
    LaunchedEffect(signedIn) { if (signedIn) People.refresh(context) }
    LaunchedEffect(start) {
        val s = start ?: return@LaunchedEffect
        when {
            s == "requests" -> stack = listOf(Route.Home(2))
            s.startsWith("group:") -> s.drop(6).toLongOrNull()?.let { stack = listOf(Route.Home(1), Route.Group(it)) }
            s.startsWith("person:") -> s.drop(7).toLongOrNull()?.let { stack = listOf(Route.Home(0), Route.Person(it)) }
            s.startsWith("ledger:g") -> s.drop(8).toLongOrNull()?.let { stack = listOf(Route.Home(1), Route.Ledger(it, null)) }
            s.startsWith("ledger:c") -> s.drop(8).toLongOrNull()?.let { stack = listOf(Route.Home(0), Route.Ledger(null, it)) }
        }
        onStartUsed()
    }
    BackHandler(enabled = stack.size > 1) { back() }

    if (!signedIn) {
        WellPage("People", onBack) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                GroupTileOf("people", "rose", 72)
                Spacer(Modifier.height(16.dp))
                Text("Sign in to use People", fontSize = 19.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Connect with family and friends, make groups, share calendars and lists, give to-dos and split bills.",
                    fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
                )
                BigButton("Sign in", onSignIn)
            }
        }
        return
    }

    // A SYNC code from a QR, a link or search.
    var codeSheet by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(People.pendingCode) {
        People.pendingCode?.let { codeSheet = it; People.pendingCode = null }
    }

    when (val r = stack.last()) {
        is Route.Home -> PeopleHome(r.tab, onTab = { stack = stack.dropLast(1) + Route.Home(it) }, onBack = onBack,
            onGroup = { go(Route.Group(it)) }, onPerson = { go(Route.Person(it)) }, onSettings = { go(Route.Settings) },
            onCode = { codeSheet = it })
        is Route.Group -> GroupPage(r.id, onBack = ::back, onPerson = { go(Route.Person(it)) }, onInvite = { go(Route.Invite(r.id)) },
            onLedger = { go(Route.Ledger(r.id, null)) }, onChat = { go(Route.Chat(r.id)) })
        is Route.Person -> PersonPage(r.account, onBack = ::back, onLedger = { go(Route.Ledger(null, it)) }, onGroup = { go(Route.Group(it)) })
        is Route.Invite -> InvitePage(r.group, onBack = ::back)
        is Route.Ledger -> LedgerScreen(r.group, r.connection, onBack = ::back)
        is Route.Chat -> com.agani.syncup.pesu.PesuGroupChatScreen(r.group, onBack = ::back)
        Route.Settings -> PeopleSettingsPage(onBack = ::back)
    }

    codeSheet?.let { c ->
        CodeSheet(c, onDismiss = { codeSheet = null }, onGroup = { codeSheet = null; go(Route.Group(it)) })
    }
}

// ============================================================================ Connections · Groups · Requests
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeopleHome(
    tab: Int, onTab: (Int) -> Unit, onBack: () -> Unit, onGroup: (Long) -> Unit, onPerson: (Long) -> Unit,
    onSettings: () -> Unit, onCode: (String) -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var connect by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val s = People.state
    val conns = People.connections
    val groups = People.groups
    val reqs = People.requestCount
    WellPage("People", onBack, scroll = false, actions = {
        BarIcon(Icons.Rounded.QrCode2, "My code", onClick = { connect = true })
        Box {
            BarIcon(Icons.Rounded.MoreVert, "More", onClick = { menu = true })
            com.agani.syncup.ui.theme.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = cs.surfaceContainerLowest) {
                DropdownMenuItem(text = { Text("People settings") }, leadingIcon = { Icon(Icons.Rounded.Settings, null) }, onClick = { menu = false; onSettings() })
                DropdownMenuItem(text = { Text("Scan a code") }, leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null) }, onClick = {
                    menu = false
                    Qr.scan(context, onCode = { text -> (Qr.parse(text)?.second ?: Qr.syncCodeIn(text) ?: text).let(onCode) })
                })
            }
        }
    }) {
        PillTabs(
            listOf("Connections · ${conns.size}", "Groups · ${groups.size}", "Requests" + if (reqs > 0) " · $reqs" else ""),
            tab, onTab, Modifier.padding(horizontal = 16.dp),
        )
        var refreshing by remember { mutableStateOf(false) }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
            refreshing = true
            scope.launch { People.refresh(context); refreshing = false }
        }, modifier = Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                if (s == null) {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        if (People.error != null) Text(People.error!!, color = cs.onSurfaceVariant) else CircularProgressIndicator()
                    }
                    return@Column
                }
                when (tab) {
                    0 -> ConnectionsTab(conns, onPerson, onConnect = { connect = true })
                    1 -> GroupsTab(groups, onGroup, onNew = { newGroup = true })
                    else -> RequestsTab(onGroup)
                }
            }
        }
    }
    if (connect) ConnectSheet(onDismiss = { connect = false }, onCode = { connect = false; onCode(it) })
    if (newGroup) GroupSheet(null, onDismiss = { newGroup = false }, onMade = { newGroup = false; onGroup(it) })
}

@Composable
private fun ConnectionsTab(conns: List<ConnectionDto>, onPerson: (Long) -> Unit, onConnect: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Spacer(Modifier.height(14.dp))
    if (conns.isEmpty()) {
        Hint("No connections yet. Share your code, or type someone's code, to connect one to one.", center = true, modifier = Modifier.padding(vertical = 16.dp))
    } else {
        WCard {
            conns.forEachIndexed { i, c ->
                if (i > 0) Line()
                val mine = People.state?.spaces.orEmpty().count { sp -> sp.mine && sp.audience.orEmpty().any { it.account == c.account } }
                val theirs = People.state?.spaces.orEmpty().count { !it.mine && it.owner == c.account }
                val inGroups = People.groupsWith(c.account).map { it.name }
                val sub = when {
                    mine + theirs > 0 -> listOfNotNull(
                        mine.takeIf { it > 0 }?.let { "You share $it list${if (it == 1) "" else "s"}" },
                        theirs.takeIf { it > 0 }?.let { "they share $it" },
                    ).joinToString(" · ")
                    inGroups.isNotEmpty() -> "In ${inGroups.first()} · nothing shared yet"
                    else -> "Nothing shared yet"
                }
                PersonRow(c.name, c.label, sub) { onPerson(c.account) }
            }
        }
        NoteCard("Only you see the labels you give people. Being in the same group doesn't connect two people.")
    }
    val out = People.state?.requests?.connectOut.orEmpty()
    if (out.isNotEmpty()) {
        Lab("Waiting for them")
        WCard {
            out.forEachIndexed { i, c ->
                if (i > 0) Line()
                PersonRow(c.name, "", "Asked to connect") {}
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    BigButton("Connect with someone", onConnect, icon = Icons.Rounded.PersonAdd)
}

@Composable
private fun GroupsTab(groups: List<GroupDto>, onGroup: (Long) -> Unit, onNew: () -> Unit) {
    val limits = People.state?.limits
    Spacer(Modifier.height(14.dp))
    if (groups.isEmpty()) {
        Hint("No groups yet. Make one for your family, friends, a trip or your office.", center = true, modifier = Modifier.padding(vertical = 16.dp))
    } else {
        WCard {
            groups.forEachIndexed { i, g ->
                if (i > 0) Line()
                val owner = g.members.orEmpty().firstOrNull { it.owner }?.name.orEmpty()
                Row2(
                    left = { GroupTile(g) }, title = g.name,
                    sub = "${g.members.orEmpty().size} members · " + if (g.mine) "you're the Owner" else "$owner is the Owner",
                    onClick = { onGroup(g.id) },
                )
            }
        }
    }
    Hint("You're in ${groups.size} of ${limits?.groups ?: 30} groups. Each group holds up to ${limits?.members ?: 20} people.")
    Spacer(Modifier.height(10.dp))
    BigButton("New group", onNew, icon = Icons.Rounded.Add)
}

@Composable
private fun RequestsTab(onGroup: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = People.state?.requests
    var answering by remember { mutableStateOf<AskDto?>(null) }
    fun done(err: String?) { if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show() }
    Spacer(Modifier.height(14.dp))
    val asks = r?.asks.orEmpty()
    val invites = r?.invites.orEmpty()
    val connects = r?.connect.orEmpty()
    if (asks.isEmpty() && invites.isEmpty() && connects.isEmpty()) {
        Hint("Nothing waiting. Ask to see, group invitations and connection requests show here — nothing joins or shows without your tap.", center = true)
    }
    asks.forEach { a ->
        RequestCard({ Avatar(a.name, 40) }, "${a.name} asks to see your calendar", "You choose which lists, and how much they see.",
            "Choose…", "Decline", onYes = { answering = a }, onNo = { scope.launch { done(People.answerAsk(context, a.id)) } })
    }
    invites.forEach { inv ->
        val g = inv.group
        RequestCard({ GroupTileOf(g?.icon ?: "home", g?.colour ?: "orange", 40) }, "${inv.by.ifBlank { "Someone" }} invites you to ${g?.name.orEmpty()}",
            "${g?.members ?: 0} members" + (inv.known.orEmpty().firstOrNull()?.let { " · $it is in it" } ?: ""), "Join", "Decline",
            onYes = { scope.launch { done(People.answerInvite(context, inv.id, true)); g?.id?.let(onGroup) } },
            onNo = { scope.launch { done(People.answerInvite(context, inv.id, false)) } })
    }
    connects.forEach { c ->
        RequestCard({ Avatar(c.name, 40) }, "${c.name} wants to connect",
            (if (c.via == "group") "From a group you're both in" else "Used your SYNC code") + (c.groups.orEmpty().firstOrNull()?.let { " · in $it with you" } ?: ""),
            "Accept", "Decline",
            onYes = { scope.launch { done(People.answerConnect(context, c.id, true)) } },
            onNo = { scope.launch { done(People.answerConnect(context, c.id, false)) } })
    }
    answering?.let { a -> AskAnswerSheet(a, onDismiss = { answering = null }) }
}

@Composable
private fun RequestCard(left: @Composable () -> Unit, title: String, sub: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    WCard(Modifier.padding(bottom = 10.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            left()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                Text(sub, fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                    SmallButton(yes, filled = true, onClick = onYes)
                    SmallButton(no, filled = false, onClick = onNo)
                }
            }
        }
    }
}

// ============================================================================ a group
@Composable
private fun GroupPage(id: Long, onBack: () -> Unit, onPerson: (Long) -> Unit, onInvite: () -> Unit, onLedger: () -> Unit, onChat: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val g = People.group(id)
    LaunchedEffect(g == null) { if (g == null) onBack() }
    if (g == null) return
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var member by remember { mutableStateOf<MemberDto?>(null) }
    var assignFor by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val members = g.members.orEmpty()
    val me = People.me
    val chat = me?.talk == true && g.talkOn >= 2
    WellPage(g.name, onBack, actions = {
        Box {
            BarIcon(Icons.Rounded.MoreVert, "More", onClick = { menu = true })
            com.agani.syncup.ui.theme.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = cs.surfaceContainerLowest) {
                if (g.mine) {
                    DropdownMenuItem(text = { Text("Name, icon & colour") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; edit = true })
                    DropdownMenuItem(text = { Text("Delete group", color = cs.error) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = cs.error) }, onClick = { menu = false; confirmDelete = true })
                } else {
                    DropdownMenuItem(text = { Text("Leave group", color = cs.error) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = cs.error) }, onClick = { menu = false; confirmLeave = true })
                }
            }
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            GroupTile(g, 68)
            Text(g.name, fontSize = 21.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(top = 8.dp))
            Text(
                "${members.size} of ${People.state?.limits?.members ?: 20} members · " + if (g.mine) "you're the Owner" else "${members.firstOrNull { it.owner }?.name ?: ""} is the Owner",
                fontSize = 13.sp, color = cs.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (chat) QuickAction(Icons.AutoMirrored.Rounded.Chat, ToolTint.BLUE, "Group chat", Modifier.weight(1f), onChat)
            QuickAction(Icons.Rounded.Receipt, ToolTint.GREEN, "Ledger", Modifier.weight(1f), onLedger)
            if (g.mine) QuickAction(Icons.Rounded.PersonAdd, ToolTint.ORANGE, "Invite", Modifier.weight(1f), onInvite)
        }
        if (!chat && me?.talk == false) Hint("No group chat here: Talk is 18+ (and opened once). Everything else in People works for everyone.")
        val shared = People.spacesIn(g.id)
        Lab("Shared with ${g.name}")
        if (shared.isEmpty()) {
            Hint("Nothing yet. Any member can share their own Calendar or Shopping lists here: Share on the list.")
        } else {
            WCard {
                shared.forEachIndexed { i, sp ->
                    if (i > 0) Line()
                    Row2(
                        left = { SpaceTile(sp.kind) }, title = sp.name.ifBlank { "List" },
                        sub = if (sp.mine) "Yours" else "${sp.ownerName}'s",
                        end = { RoleChip(if (sp.mine) sp.shares.orEmpty().firstOrNull { it.group == g.id }?.role else sp.role) },
                    )
                }
            }
        }
        Lab("Members")
        WCard {
            members.forEachIndexed { i, m ->
                if (i > 0) Line()
                val isMe = m.account == People.myId
                val conn = People.connectionWith(m.account)
                Row2(
                    left = { Avatar(m.name, 36) },
                    title = m.name + if (isMe) " (you)" else "",
                    sub = conn?.let { "Connected" + (it.label.takeIf { l -> l.isNotBlank() }?.let { l -> " · $l" } ?: "") },
                    end = { if (m.owner) RoleChip("owner", "Owner") },
                    onClick = if (isMe) null else ({ member = m }),
                )
            }
        }
        if (g.mine && g.invited.orEmpty().isNotEmpty()) {
            Lab("Invited · waiting")
            WCard {
                g.invited.orEmpty().forEachIndexed { i, n ->
                    if (i > 0) Line()
                    Row2(left = { Avatar(n.name, 36) }, title = n.name, sub = "Hasn't answered yet", end = {
                        BarIcon(Icons.Rounded.Close, "Cancel invitation", tint = cs.onSurfaceVariant, onClick = {
                            scope.launch { People.uninvite(context, g.id, n.account)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
                        })
                    })
                }
            }
        }
    }

    member?.let { m ->
        MemberSheet(g, m, onDismiss = { member = null }, onPerson = { member = null; onPerson(m.account) },
            onAssign = { member = null; assignFor = m.account to m.name })
    }
    assignFor?.let { (aid, name) -> QuickAssignSheet(aid, name, g.id, onDismiss = { assignFor = null }) }
    if (edit) GroupSheet(g, onDismiss = { edit = false }, onMade = { edit = false })
    if (confirmDelete) {
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${g.name}?") },
            text = {
                Text(
                    "This deletes, for all ${members.size} members: the group and its members list, its ledger, and its Talk group chat with every " +
                        "message in it. Lists shared into ${g.name} stay with their owners. This can't be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { People.deleteGroup(context, g.id)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } ?: onBack() }
                }) { Text("Delete", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    if (confirmLeave) {
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave ${g.name}?") },
            text = { Text("Your lists stop being shared there, and your messages in its group chat are deleted. Your connections stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    scope.launch { People.leaveGroup(context, g.id)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } ?: onBack() }
                }) { Text("Leave", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberSheet(g: GroupDto, m: MemberDto, onDismiss: () -> Unit, onPerson: () -> Unit, onAssign: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val connected = People.connectionWith(m.account) != null
    var confirmRemove by remember { mutableStateOf(false) }
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(m.name, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 20.dp))
            Text(if (m.owner) "Owner of ${g.name}" else "Member of ${g.name}", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
            OptionRow(Icons.Rounded.AssignmentInd, "Assign a to-do", null, onClick = onAssign)
            if (connected) OptionRow(Icons.Rounded.Groups, "Open ${m.name}'s page", null, onClick = onPerson)
            else OptionRow(Icons.Rounded.PersonAdd, "Connect with ${m.name}", "For personal sharing, outside ${g.name}") {
                scope.launch {
                    val err = People.connectMember(context, m.account)
                    Toast.makeText(context, err ?: "Asked ${m.name} to connect", Toast.LENGTH_LONG).show()
                    onDismiss()
                }
            }
            if (g.mine) {
                OptionRow(Icons.Rounded.SwapHoriz, "Make ${m.name} the Owner", "You become a Member") {
                    scope.launch { People.makeOwner(context, g.id, m.account)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }; onDismiss() }
                }
                OptionRow(Icons.Rounded.Close, "Remove from ${g.name}", "Their messages in the group chat are deleted too", danger = true) { confirmRemove = true }
            }
        }
    }
    if (confirmRemove) {
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${m.name}?") },
            text = { Text("They leave ${g.name}: its lists, ledger and group chat. Their messages in the group chat are deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch { People.removeMember(context, g.id, m.account)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }; onDismiss() }
                }) { Text("Remove", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

/** New group, or the group's name, icon and colour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupSheet(g: GroupDto?, onDismiss: () -> Unit, onMade: (Long) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(g?.name.orEmpty()) }
    var icon by remember { mutableStateOf(g?.icon ?: "home") }
    var colour by remember { mutableStateOf(g?.colour ?: "orange") }
    var busy by remember { mutableStateOf(false) }
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(if (g == null) "New group" else "Edit group", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { GroupTileOf(icon, colour, 64) }
            OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth())
            Text("Icon", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GROUP_ICONS.forEach { ic ->
                    val on = ic == icon
                    val t = groupTint(colour)
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(if (on) t.tile else cs.surfaceContainer)
                            .then(if (on) Modifier.border(2.dp, t.icon, RoundedCornerShape(14.dp)) else Modifier).clickable { icon = ic },
                        contentAlignment = Alignment.Center,
                    ) { Icon(groupIcon(ic), ic, tint = if (on) t.icon else cs.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
                }
            }
            Text("Colour", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GROUP_COLOURS.forEach { c ->
                    val t = groupTint(c)
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(t.icon)
                            .then(if (c == colour) Modifier.border(3.dp, cs.onSurface, CircleShape) else Modifier).clickable { colour = c },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallButton("Cancel", filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                SmallButton(if (busy) "…" else if (g == null) "Create" else "Save", filled = true, modifier = Modifier.weight(1f)) {
                    if (name.isBlank() || busy) return@SmallButton
                    busy = true
                    scope.launch {
                        if (g == null) {
                            People.newGroup(context, name.trim(), icon, colour).fold(
                                onSuccess = { onMade(it) },
                                onFailure = { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() },
                            )
                        } else {
                            People.editGroup(context, g.id, name.trim(), icon, colour)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                            onMade(g.id)
                        }
                        busy = false
                    }
                }
            }
            if (g == null) Text("You become its Owner.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

// ============================================================================ invite
@Composable
private fun InvitePage(groupId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val g = People.group(groupId) ?: run { LaunchedEffect(Unit) { onBack() }; return }
    val code = g.code.orEmpty()
    val members = g.members.orEmpty().map { it.account }.toSet()
    val invited = g.invited.orEmpty().map { it.account }.toSet()
    val candidates = People.connections.filter { it.account !in members && it.account !in invited }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    val left = (People.state?.limits?.members ?: 20) - members.size - invited.size
    WellPage("Invite to ${g.name}", onBack) {
        CodeCard(code, "Scan with SyncUp, or type the code in SyncUp's search")
        Lab("Or add your connections")
        if (candidates.isEmpty()) Hint("All your connections are in ${g.name} or invited already.")
        else WCard {
            candidates.forEachIndexed { i, c ->
                if (i > 0) Line()
                val on = c.account in picked
                Row2(left = { Avatar(c.name, 36) }, title = c.name, sub = "Your connection", end = {
                    Checkbox(on, { picked = if (it) picked + c.account else picked - c.account })
                }, onClick = { picked = if (on) picked - c.account else picked + c.account })
            }
        }
        Hint("They still have to accept. $left of ${People.state?.limits?.members ?: 20} places left.")
        if (picked.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            BigButton("Invite ${picked.size}", {
                scope.launch {
                    val err = People.invite(context, g.id, picked.toList())
                    Toast.makeText(context, err ?: "Invited", Toast.LENGTH_LONG).show()
                    if (err == null) picked = emptySet()
                }
            })
        }
    }
}

/** A SYNC code with its QR, Copy and Share. */
@Composable
private fun CodeCard(code: String, hint: String) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val shown = Qr.syncShown(code)
    val link = Qr.link(Qr.PEOPLE, code)
    WCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(shown, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, color = cs.onSurface, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            Box(Modifier.padding(vertical = 12.dp).clip(RoundedCornerShape(18.dp)).background(androidx.compose.ui.graphics.Color.White).padding(10.dp)) {
                com.agani.syncup.qr.QrImage(link, 180.dp)
            }
            Text(hint, fontSize = 12.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                PillButton(Icons.Rounded.ContentCopy, "Copy code", Modifier.weight(1f)) {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SyncUp code", shown))
                    Toast.makeText(context, "Copied $shown", Toast.LENGTH_SHORT).show()
                }
                PillButton(Icons.Rounded.Share, "Share link", Modifier.weight(1f)) {
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "Connect with me on SyncUp: $shown\n$link"), "Share"))
                    }
                }
            }
        }
    }
}

// ============================================================================ connect: my code, someone's code
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectSheet(onDismiss: () -> Unit, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var typed by remember { mutableStateOf("") }
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("Connect with someone", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 20.dp, bottom = 4.dp))
            Text("Your code: they type it, scan it, or open the link. Or type theirs.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
            People.me?.code?.let { CodeCard(it, "Anyone with this code can ask to connect — you accept or decline.") }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
                OutlinedTextField(typed, { typed = it.take(20) }, label = { Text("Their code") }, placeholder = { Text("SYNC-ABCD-EFGH") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                BarIcon(Icons.Rounded.QrCodeScanner, "Scan", onClick = {
                    Qr.scan(context, onCode = { text -> onCode(Qr.parse(text)?.second ?: Qr.syncCodeIn(text) ?: text) })
                })
            }
            BigButton("Find", { onCode(typed) }, enabled = Qr.codeOf(typed).length == 8)
        }
    }
}

/** What a code is (a person or a group), then Connect / Join. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodeSheet(code: String, onDismiss: () -> Unit, onGroup: (Long) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<CodeDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(code) {
        People.lookup(context, code).fold(onSuccess = { found = it }, onFailure = { error = if (it.message?.contains("Something") == true) "No one has that code." else it.message })
    }
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val f = found
            when {
                error != null -> Text(error!!, fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                f == null -> CircularProgressIndicator(Modifier.padding(24.dp))
                f.kind == "person" -> {
                    Avatar(f.name, 64)
                    Text(f.name, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(top = 10.dp))
                    Text(when {
                        f.me -> "That's your own code."
                        f.state == "open" -> "You're connected."
                        f.state == "request" -> "A request is waiting."
                        else -> "They accept or decline your request."
                    }, fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 18.dp))
                    if (!f.me && f.state != "open") BigButton(if (busy) "…" else "Connect with ${f.name}", {
                        busy = true
                        scope.launch {
                            val err = People.connect(context, code)
                            Toast.makeText(context, err ?: "Asked ${f.name} to connect", Toast.LENGTH_LONG).show()
                            onDismiss()
                        }
                    })
                }
                f.kind == "group" -> {
                    GroupTileOf(f.icon, f.colour, 64)
                    Text(f.name, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(top = 10.dp))
                    Text("${f.members} members · ${f.ownerName} is the Owner", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 18.dp))
                    BigButton(if (f.member) "Open ${f.name}" else if (busy) "…" else "Join ${f.name}", {
                        if (f.member) {
                            People.groups.firstOrNull { it.name == f.name }?.let { onGroup(it.id) } ?: onDismiss()
                            return@BigButton
                        }
                        busy = true
                        scope.launch {
                            People.join(context, code).fold(onSuccess = { onGroup(it) }, onFailure = {
                                Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                                onDismiss()
                            })
                        }
                    })
                }
                else -> Text("No one has that code.", fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            }
        }
    }
}

// ============================================================================ a connection's page
@Composable
private fun PersonPage(account: Long, onBack: () -> Unit, onLedger: (Long) -> Unit, onGroup: (Long) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val c = People.connectionWith(account)
    val name = c?.name ?: People.nameOf(account)
    var menu by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var assign by remember { mutableStateOf(false) }
    val asked = account in People.state?.requests?.asksOut.orEmpty()
    WellPage(name, onBack, actions = {
        if (c != null) Box {
            BarIcon(Icons.Rounded.MoreVert, "More", onClick = { menu = true })
            com.agani.syncup.ui.theme.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = cs.surfaceContainerLowest) {
                DropdownMenuItem(text = { Text("Label") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; label = true })
                DropdownMenuItem(text = { Text("Remove connection", color = cs.error) }, leadingIcon = { Icon(Icons.Rounded.LinkOff, null, tint = cs.error) }, onClick = { menu = false; confirmRemove = true })
            }
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(name, 68)
            Text(name, fontSize = 21.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(top = 8.dp))
            Text(
                listOfNotNull(c?.label?.takeIf { it.isNotBlank() }, c?.let { "connected since " + since(it.sinceMs) } ?: "In your groups").joinToString(" · "),
                fontSize = 13.sp, color = cs.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            QuickAction(Icons.Rounded.AssignmentInd, ToolTint.BLUE, "Assign", Modifier.weight(1f)) { assign = true }
            if (c != null) QuickAction(Icons.Rounded.QuestionMark, ToolTint.VIOLET, if (asked) "Asked" else "Ask to see", Modifier.weight(1f)) {
                if (!asked) scope.launch { Toast.makeText(context, People.ask(context, account) ?: "Asked $name to share their calendar", Toast.LENGTH_LONG).show() }
            }
            if (c != null) QuickAction(Icons.Rounded.Receipt, ToolTint.GREEN, "Split", Modifier.weight(1f)) { onLedger(c.id) }
        }
        val spaces = People.state?.spaces.orEmpty()
        val mine = spaces.filter { sp -> sp.mine && sp.audience.orEmpty().any { it.account == account } }
        val theirs = spaces.filter { !it.mine && it.owner == account }
        Lab("You share with $name")
        if (mine.isEmpty()) Hint("Nothing yet. Share a list from Calendar or Shopping: Share on the list.")
        else WCard {
            mine.forEachIndexed { i, sp ->
                if (i > 0) Line()
                val role = sp.audience.orEmpty().first { it.account == account }.role
                val via = sp.shares.orEmpty().firstOrNull { it.account == account && it.via == null }
                Row2(left = { SpaceTile(sp.kind) }, title = sp.name.ifBlank { "List" },
                    sub = if (via != null) "Just with $name" else "Through " + (sp.groups.orEmpty().mapNotNull { People.group(it)?.name }.firstOrNull() ?: "a group"),
                    end = { RoleChip(role) })
            }
        }
        Lab("$name shares with you")
        if (theirs.isEmpty()) Hint(if (c != null) "Nothing yet. Ask to see asks them to share their calendar." else "Nothing yet.")
        else WCard {
            theirs.forEachIndexed { i, sp ->
                if (i > 0) Line()
                Row2(left = { SpaceTile(sp.kind) }, title = sp.name.ifBlank { "List" }, sub = "$name's", end = { RoleChip(sp.role) })
            }
        }
        if (c != null) {
            Lab("Between you")
            val net = People.ledgerNet(connection = c.id)
            WCard(onClick = { onLedger(c.id) }) {
                Row2(left = { SpaceTile("ledger") }, title = when {
                    net == null || net.net == 0L -> "All settled"
                    net.net > 0 -> "$name owes you"
                    else -> "You owe $name"
                }, sub = "${net?.count ?: 0} entries between you", end = {
                    if (net != null && net.net != 0L) Text(rupees(kotlin.math.abs(net.net)), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        color = if (net.net > 0) ToolTint.GREEN.icon else ToolTint.ROSE.icon)
                }, onClick = { onLedger(c.id) })
            }
        }
        val together = People.groupsWith(account)
        if (together.isNotEmpty()) {
            Lab("Groups you're both in")
            WCard {
                together.forEachIndexed { i, g ->
                    if (i > 0) Line()
                    Row2(left = { GroupTile(g, 36) }, title = g.name, sub = "${g.members.orEmpty().size} members", onClick = { onGroup(g.id) })
                }
            }
        }
    }
    if (assign) QuickAssignSheet(account, name, People.groupsWith(account).firstOrNull()?.id.takeIf { c == null }, onDismiss = { assign = false })
    if (label && c != null) {
        var text by remember { mutableStateOf(c.label) }
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { label = false },
            title = { Text("Label for ${c.name}") },
            text = {
                Column {
                    OutlinedTextField(text, { text = it.take(30) }, placeholder = { Text("Husband, Brother, Boss…") }, singleLine = true)
                    Text("Only you see it.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = { TextButton(onClick = { label = false; scope.launch { People.label(context, c.id, text.trim()) } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { label = false }) { Text("Cancel") } },
        )
    }
    if (confirmRemove && c != null) {
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${c.name}?") },
            text = { Text("What you share with each other directly stops, and the ledger between you is deleted. Groups you're both in stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch { People.removeConnection(context, c.id)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } ?: onBack() }
                }) { Text("Remove", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

private fun since(ms: Long): String = if (ms <= 0) "" else java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(ms))

// ============================================================================ Ask to see: answering
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AskAnswerSheet(a: AskDto, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    remember { com.agani.syncup.calendar.CalendarStore.init(context) }
    val lists = remember { com.agani.syncup.calendar.CalendarStore.lists.filter { Spaces.spaceOf(it.id) == null } }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var role by remember { mutableIntStateOf(0) }
    val roles = listOf("busy", "view", "edit")
    var busy by remember { mutableStateOf(false) }
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            Text("${a.name} asks to see your calendar", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp))
            Text("Pick the lists, then how much they see.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
            lists.forEach { l ->
                val sp = People.spaceFor("tasklist", l.id)
                val already = sp?.audience.orEmpty().firstOrNull { it.account == a.account }
                Row2(
                    left = { Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color(l.color.toInt()).copy(alpha = .2f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.CalendarMonth, null, tint = androidx.compose.ui.graphics.Color(l.color.toInt()), modifier = Modifier.size(18.dp)) } },
                    title = l.name,
                    sub = if (already != null) "Already shared · ${Spaces.roleLabel(already.role)}" else null,
                    end = { if (already == null) Checkbox(l.id in picked, { picked = if (it) picked + l.id else picked - l.id }) else RoleChip(already.role) },
                    onClick = if (already == null) ({ picked = if (l.id in picked) picked - l.id else picked + l.id }) else null,
                )
            }
            Spacer(Modifier.height(12.dp))
            PillTabs(listOf("Busy only", "Viewer", "Editor"), role, { role = it }, Modifier.padding(horizontal = 8.dp))
            Text(roleHelp(roles[role]), fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp)) {
                SmallButton("Decline", filled = false, modifier = Modifier.weight(1f)) {
                    scope.launch { People.answerAsk(context, a.id); onDismiss() }
                }
                SmallButton(if (busy) "…" else "Allow", filled = true, modifier = Modifier.weight(1f)) {
                    if (picked.isEmpty() || busy) return@SmallButton
                    busy = true
                    scope.launch {
                        var err: String? = null
                        for (id in picked) {
                            val l = lists.first { it.id == id }
                            val now = People.spaceFor("tasklist", id)?.shares.orEmpty().filterNot { it.account == a.account && it.via == null }
                            err = People.share(context, "tasklist", id, l.name, l.syncJson(), now + ShareDto(account = a.account, role = roles[role])) ?: err
                        }
                        People.answerAsk(context, a.id)
                        busy = false
                        Toast.makeText(context, err ?: "Shared with ${a.name}", Toast.LENGTH_LONG).show()
                        onDismiss()
                    }
                }
            }
        }
    }
}

// ============================================================================ People settings
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeopleSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val me = People.me
    var adding by remember { mutableStateOf(false) }
    val askFirst = me?.askFirst.orEmpty()
    WellPage("People settings", onBack) {
        Spacer(Modifier.height(8.dp))
        WCard {
            com.agani.syncup.wellbeing.SwitchLine(
                "Accept to-dos and reminders automatically", "From your connections and groups", me?.autoAccept != false,
                { on -> scope.launch { People.settings(context, autoAccept = on)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } } },
            )
        }
        Lab("Ask me first")
        WCard {
            askFirst.forEachIndexed { i, aid ->
                if (i > 0) Line()
                Row2(left = { Avatar(People.nameOf(aid), 36) }, title = People.nameOf(aid), sub = "Their to-dos wait for you", end = {
                    BarIcon(Icons.Rounded.Close, "Remove", tint = cs.onSurfaceVariant, onClick = {
                        scope.launch { People.settings(context, askFirst = askFirst - aid) }
                    })
                })
            }
            if (askFirst.isNotEmpty()) Line()
            Row2(left = { Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = cs.primary) } },
                title = "Add someone", sub = null, onClick = { adding = true })
        }
        NoteCard(
            if (me?.autoAccept == false) "Auto-accept is off: every to-do and reminder waits at the top of To-do until you accept or decline it."
            else "To-dos from the people above wait at the top of To-do until you accept or decline them. Everyone else's go straight in.",
        )
        Lab("Your code")
        me?.code?.let { CodeCard(it, "Share it to connect. You accept or decline every request.") }
    }
    if (adding) {
        val options = People.assignables().distinctBy { it.account }.filter { it.account !in askFirst }
        com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = { adding = false }, containerColor = cs.surfaceContainerLowest) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                Text("Ask me first for…", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
                if (options.isEmpty()) Text("No one else to add.", color = cs.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                options.forEach { p ->
                    Row2(left = { Avatar(p.name, 32) }, title = p.name, sub = p.group?.name ?: "Connection", onClick = {
                        adding = false
                        scope.launch { People.settings(context, askFirst = askFirst + p.account) }
                    })
                }
            }
        }
    }
}

// ============================================================================ quick "Assign a to-do"
/** From a person or a group member: a to-do (title, day) that goes straight to them. It's kept in my To-do too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickAssignSheet(account: Long, name: String, group: Long?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var title by remember { mutableStateOf("") }
    var day by remember { mutableIntStateOf(0) }
    remember { com.agani.syncup.calendar.CalendarStore.init(context) }
    val today = com.agani.syncup.calendar.Days.today()
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text("A to-do for $name", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
            Text(
                if (account in People.asksFirstMe) "$name checks to-dos first: it waits for their yes." else "It goes straight into $name's To-do. The reminder rings on their phone.",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            OutlinedTextField(title, { title = it.take(200) }, label = { Text("What to do?") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                listOf(0 to "No date", today to "Today", com.agani.syncup.calendar.Days.add(today, 1) to "Tomorrow").forEach { (d, label) ->
                    SmallButton(label, filled = day == d) { day = d }
                }
            }
            Text("For a time, reminders or steps, use New to-do in Calendar → Assign to.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(16.dp))
            BigButton("Give to $name", {
                val task = com.agani.syncup.calendar.Task(title = title.trim(), day = day, reminders = if (day > 0) listOf(0) else emptyList())
                com.agani.syncup.calendar.CalendarStore.save(task)
                People.background(context) {
                    People.assign(context, account, group, task.id, task.syncJson()).fold(
                        onSuccess = { aid ->
                            com.agani.syncup.calendar.CalendarStore.task(task.id)?.let { com.agani.syncup.calendar.CalendarStore.save(it.copy(assignId = aid, assignTo = account, assignName = name)) }
                            null
                        },
                        onFailure = { it.message ?: "Couldn't give it to $name." },
                    )
                }
                Toast.makeText(context, "Given to $name", Toast.LENGTH_SHORT).show()
                onDismiss()
            }, enabled = title.isNotBlank(), modifier = Modifier.padding(horizontal = 0.dp))
        }
    }
}

// ============================================================================ small parts
@Composable
internal fun Line() = Box(Modifier.fillMaxWidth().padding(start = 64.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))

@Composable
internal fun Row2(
    left: @Composable () -> Unit, title: String, sub: String?, end: @Composable () -> Unit = {}, onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        left()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) Text(sub, fontSize = 12.5.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        end()
        if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp).size(20.dp))
    }
}

@Composable
private fun PersonRow(name: String, label: String, sub: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row2(left = { Avatar(name, 36) }, title = name, sub = sub, end = {
        if (label.isNotBlank()) Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainer).padding(horizontal = 7.dp, vertical = 2.dp))
    }, onClick = onClick)
}

@Composable
private fun QuickAction(icon: ImageVector, tint: ToolTint, label: String, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerLowest).clickable(onClick = onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(tint.tile), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint.icon, modifier = Modifier.size(20.dp))
        }
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
internal fun SpaceTile(kind: String) {
    val (icon, tint) = when (kind) {
        "shoplist" -> Icons.Rounded.ShoppingCart to ToolTint.GREEN
        "cycle" -> Icons.Rounded.Favorite to ToolTint.ROSE
        "ledger" -> Icons.Rounded.Receipt to ToolTint.GREEN
        else -> Icons.Rounded.CalendarMonth to ToolTint.INDIGO
    }
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(tint.tile), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint.icon, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun NoteCard(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(cs.secondaryContainer).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Icon(Icons.Rounded.Info, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSecondaryContainer)
    }
}

@Composable
internal fun SmallButton(text: String, filled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(40.dp).clip(CircleShape).background(if (filled) cs.primary else cs.surfaceContainerLowest)
            .then(if (filled) Modifier else Modifier.border(1.dp, cs.outlineVariant, CircleShape))
            .clickable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (filled) cs.onPrimary else cs.onSurface, maxLines = 1) }
}

@Composable
private fun OptionRow(icon: ImageVector, title: String, sub: String?, danger: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Icon(icon, null, tint = if (danger) cs.error else cs.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontSize = 15.sp, color = if (danger) cs.error else cs.onSurface)
            if (sub != null) Text(sub, fontSize = 12.5.sp, color = if (danger) cs.error else cs.onSurfaceVariant)
        }
    }
}


/** "₹1,380", "₹1,00,000", "₹5.50" (paise in) — grouped the Indian way on every phone. */
fun rupees(paise: Long): String {
    val r = (paise / 100).toString()
    val p = paise % 100
    val grouped = if (r.length <= 3) r else {
        val head = r.dropLast(3)
        head.reversed().chunked(2).joinToString(",").reversed() + "," + r.takeLast(3)
    }
    return "₹$grouped" + if (p != 0L) ".%02d".format(p) else ""
}

// ============================================================================ before deleting the account
/**
 * Settings → Account → Delete account asks this first (user, 3 Dec 2026; mockup People 11): the groups I own — hand
 * each over to a member, or it's deleted for everyone with its ledger and Talk chat — and what else goes. No groups
 * owned: [onContinue] straight away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeforeDeleteSheet(onContinue: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<BeforeDeleteDto?>(null) }
    var handing by remember { mutableStateOf<OwnedGroupDto?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        People.beforeDelete(context).fold(
            onSuccess = { if (it.owned.isNullOrEmpty() && it.connections == 0 && it.memberOf.isNullOrEmpty()) onContinue() else info = it },
            onFailure = { onContinue() },  // People can't be reached: the server still tidies up when the account goes
        )
    }
    val i = info ?: return
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            Text("Before you delete your account", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp))
            val owned = i.owned.orEmpty()
            if (owned.isNotEmpty()) {
                Text("You own ${owned.size} group${if (owned.size == 1) "" else "s"}.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                owned.forEach { g ->
                    Row2(left = { GroupTileOf(g.icon, g.colour, 32) }, title = g.name, sub = "${g.members.orEmpty().size + 1} members", end = {
                        if (g.members.orEmpty().isNotEmpty()) SmallButton("Hand over", filled = false) { handing = g }
                    })
                }
                Text(
                    "Pick a member to become its Owner. A group you don't hand over is deleted for everyone, with its ledger and Talk chat.",
                    fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp),
                )
            }
            SubLabel("Also deleted")
            if (i.connections > 0) Row2(left = { SpaceTile("people") }, title = "Your ${i.connections} connection${if (i.connections == 1) "" else "s"}", sub = null)
            if (!i.memberOf.isNullOrEmpty()) Row2(left = { SpaceTile("people") }, title = "You leave " + i.memberOf.joinToString(" and "), sub = "Your messages in their chats go too")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp)) {
                SmallButton("Cancel", filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                SmallButton("Delete account", filled = true, modifier = Modifier.weight(1f), onClick = onContinue)
            }
        }
    }
    handing?.let { g ->
        com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = { handing = null }, containerColor = cs.surfaceContainerLowest) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                Text("Who owns ${g.name} now?", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
                g.members.orEmpty().forEach { m ->
                    Row2(left = { Avatar(m.name, 32) }, title = m.name, sub = null, onClick = {
                        handing = null
                        scope.launch {
                            People.makeOwner(context, g.id, m.account)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                            tick++
                        }
                    })
                }
            }
        }
    }
}
