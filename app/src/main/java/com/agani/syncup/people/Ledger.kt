package com.agani.syncup.people

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.music.ToolTint
import com.agani.syncup.wellbeing.BigButton
import com.agani.syncup.wellbeing.Hint
import com.agani.syncup.wellbeing.Lab
import com.agani.syncup.wellbeing.WCard
import com.agani.syncup.wellbeing.WellPage
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.launch

/**
 * The Split ledger (user, 3 Dec 2026; mockup section 7): one per group, one between any two connections. Who owes
 * whom (each expense: everyone in it owes the payer their share), every expense, Mark paid, Add an expense — equal
 * shares to the paisa, rupees (₹) only. Everyone in it sees the same lines; who added a line (or the group's Owner)
 * can delete it.
 */
@Composable
fun LedgerScreen(group: Long?, connection: Long?, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var ledger by remember { mutableStateOf<LedgerDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<EntryDto?>(null) }
    var paying by remember { mutableStateOf<BalanceDto?>(null) }
    val g = group?.let { People.group(it) }
    val c = connection?.let { id -> People.connections.firstOrNull { it.id == id } }
    val title = g?.let { "${it.name} ledger" } ?: c?.let { "You and ${it.name}" } ?: "Ledger"
    LaunchedEffect(group, connection, People.version) {
        People.ledger(context, group, connection).fold(onSuccess = { ledger = it; error = null }, onFailure = { error = it.message })
    }
    WellPage(title, onBack) {
        val l = ledger
        if (l == null) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                if (error != null) Text(error!!, color = cs.onSurfaceVariant) else CircularProgressIndicator()
            }
            return@WellPage
        }
        val owe = l.net < 0
        val tint = if (owe) ToolTint.ROSE else ToolTint.GREEN
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tint.tile).padding(18.dp)) {
            Text(
                when {
                    l.net == 0L -> "All settled"
                    owe && c != null -> "You owe ${c.name}"
                    owe -> "You owe"
                    c != null -> "${c.name} owes you"
                    else -> "You are owed"
                },
                fontSize = 13.sp, color = tint.icon,
            )
            Text(rupees(kotlin.math.abs(l.net)), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = tint.icon)
            Text(if (g != null) "Everyone in ${g.name} sees the same lines" else "Only you two see this", fontSize = 13.sp, color = tint.icon)
        }
        val balances = l.balances.orEmpty()
        if (c != null && l.net != 0L) {
            Spacer(Modifier.height(10.dp))
            BigButton("Mark ${rupees(kotlin.math.abs(l.net))} paid", {
                paying = balances.firstOrNull() ?: BalanceDto(c.account, c.name, -l.net)
            }, icon = Icons.Rounded.Check)
        }
        if (g != null) {
            Lab("Balances")
            if (balances.isEmpty()) Hint("Nobody owes anybody.")
            else WCard {
                balances.forEachIndexed { i, b ->
                    if (i > 0) Line()
                    Row2(left = { Avatar(b.name, 36) }, title = b.name, sub = if (b.paise > 0) "owes you" else "you owe", end = {
                        Text(rupees(kotlin.math.abs(b.paise)), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            color = if (b.paise > 0) ToolTint.GREEN.icon else ToolTint.ROSE.icon, modifier = Modifier.padding(end = 8.dp))
                        SmallButton("Mark paid", filled = false) { paying = b }
                    })
                }
            }
        }
        Lab("Expenses")
        val entries = l.entries.orEmpty()
        if (entries.isEmpty()) Hint("No expenses yet. Add one: who paid, and who it's split between.")
        else WCard {
            entries.forEachIndexed { i, e ->
                if (i > 0) Line()
                EntryRow(e, l.me, onLong = { deleting = e })
            }
        }
        Spacer(Modifier.height(14.dp))
        BigButton("Add an expense", { adding = true }, icon = Icons.Rounded.Add)
        if (c != null) NoteCard("${g?.name ?: "Group"} expenses stay in the group's ledger. This one is only between you two.")
    }

    val l = ledger
    if (adding && l != null) AddExpenseSheet(l, g?.name, onDismiss = { adding = false }) { body ->
        scope.launch {
            People.ledgerAdd(context, body).fold(
                onSuccess = { ledger = it; adding = false },
                onFailure = { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() },
            )
        }
    }
    paying?.let { b ->
        val amount = kotlin.math.abs(b.paise)
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { paying = null },
            title = { Text("Mark ${rupees(amount)} paid?") },
            text = { Text(if (b.paise > 0) "${b.name} paid you ${rupees(amount)}. It's settled for everyone." else "You paid ${b.name} ${rupees(amount)}. It's settled for everyone.") },
            confirmButton = {
                TextButton(onClick = {
                    paying = null
                    val me = l?.me ?: People.myId
                    val body = target(group, connection).apply {
                        addProperty("kind", "payment")
                        addProperty("paise", amount)
                        addProperty("paid_by", if (b.paise > 0) b.account else me)
                        addProperty("to", if (b.paise > 0) me else b.account)
                    }
                    scope.launch {
                        People.ledgerAdd(context, body).fold(onSuccess = { ledger = it }, onFailure = { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() })
                    }
                }) { Text("Mark paid") }
            },
            dismissButton = { TextButton(onClick = { paying = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { e ->
        com.agani.syncup.ui.theme.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${e.title}”?") },
            text = { Text("It goes for everyone in this ledger. Only who added it (or the group's Owner) can delete it.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        People.ledgerDelete(context, e.id).fold(onSuccess = { ledger = it }, onFailure = { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() })
                    }
                }) { Text("Delete", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

private fun target(group: Long?, connection: Long?) = JsonObject().apply {
    if (group != null) addProperty("group", group) else addProperty("connection", connection)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(e: EntryDto, me: Long, onLong: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mine = e.paidBy == me
    val date = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(e.atMs))
    val sub = if (e.kind == "payment") {
        val to = e.shares.orEmpty().firstOrNull()
        "${if (mine) "You" else e.paidByName} paid ${if (to?.id == me) "you" else to?.name.orEmpty()} · $date"
    } else {
        val n = e.shares.orEmpty().size
        val with = e.shares.orEmpty().map { if (it.id == me) "you" else it.name }
        "Paid by ${if (mine) "you" else e.paidByName} · " + (if (n == 2) with.joinToString(" and ") else "split $n ways") + " · $date"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).combinedClickable(onClick = {}, onLongClick = onLong, onLongClickLabel = "Delete")
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        val t = if (e.kind == "payment") ToolTint.SLATE else if (mine) ToolTint.GREEN else ToolTint.ROSE
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(t.tile), contentAlignment = Alignment.Center) {
            Icon(if (e.kind == "payment") Icons.Rounded.Check else Icons.Rounded.Receipt, null, tint = t.icon, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (e.kind == "payment") "Paid back" else e.title, fontSize = 15.sp, color = cs.onSurface)
            Text(sub, fontSize = 12.5.sp, color = cs.onSurfaceVariant, maxLines = 2)
        }
        Text(rupees(e.paise), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (e.kind == "payment") cs.onSurfaceVariant else t.icon)
    }
}

/** Add an expense: what, how much, who paid, and who it's split between (equal, to the paisa). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddExpenseSheet(l: LedgerDto, groupName: String?, onDismiss: () -> Unit, onAdd: (JsonObject) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val members = l.members.orEmpty()
    var title by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var paidBy by remember { mutableStateOf(l.me) }
    var split by remember { mutableStateOf(members.map { it.account }.toSet()) }
    val paise = com.agani.syncup.shopping.Split.paise(amount) ?: 0L
    val each = if (split.isNotEmpty()) paise / split.size else 0L
    fun nameOf(a: Long) = if (a == l.me) "You" else members.firstOrNull { it.account == a }?.name.orEmpty()
    com.agani.syncup.ui.theme.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text("Add an expense", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
            OutlinedTextField(title, { title = it.take(80) }, label = { Text("What was it?") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
            OutlinedTextField(amount, { v -> com.agani.syncup.shopping.Split.accept(v)?.let { amount = it } }, label = { Text("Amount") }, prefix = { Text("₹") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Text("Paid by", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                members.forEach { m -> SmallButton(nameOf(m.account), filled = paidBy == m.account) { paidBy = m.account } }
            }
            Text(
                "Split between" + if (split.isNotEmpty() && paise > 0) " · ${rupees(each)} each" else "",
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                members.forEach { m ->
                    val on = m.account in split
                    SmallButton(nameOf(m.account), filled = on) { split = if (on) split - m.account else split + m.account }
                }
            }
            Text("Equal shares, to the paisa. Rupees (₹) only for now.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallButton("Cancel", filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                SmallButton("Add", filled = true, modifier = Modifier.weight(1f)) {
                    if (title.isBlank() || paise <= 0 || split.isEmpty()) return@SmallButton
                    onAdd(target(l.group, l.connection).apply {
                        addProperty("title", title.trim())
                        addProperty("paise", paise)
                        addProperty("paid_by", paidBy)
                        add("split", JsonArray().apply { members.map { it.account }.filter { it in split }.forEach { add(it) } })
                    })
                }
            }
            if (groupName != null) Text("Everyone in $groupName sees it.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

// ============================================================================ in Shopping
/** Shopping → Split bill: each group's ledger and each connection's, with where I stand. */
@Composable
fun LedgersCard(onLedger: (group: Long?, connection: Long?) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    remember { People.init(context) }
    LaunchedEffect(Unit) { People.refreshSoon(context, 0) }
    @Suppress("UNUSED_VARIABLE") val v = People.version
    val groups = People.groups
    val conns = People.connections
    if (groups.isEmpty() && conns.isEmpty()) {
        Text(
            "Ledgers: make a group or connect with someone in Settings → People to keep a running Split with them.",
            fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 14.dp),
        )
        return
    }
    Text("Ledgers", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 16.dp, bottom = 10.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerLowest)) {
        var first = true
        groups.forEach { g ->
            if (!first) Line()
            first = false
            val net = People.ledgerNet(group = g.id)
            Row2(left = { GroupTile(g, 36) }, title = g.name, sub = netText(net?.net ?: 0, null), end = { NetAmount(net?.net ?: 0) }, onClick = { onLedger(g.id, null) })
        }
        conns.forEach { c ->
            if (!first) Line()
            first = false
            val net = People.ledgerNet(connection = c.id)
            Row2(left = { Avatar(c.name, 36) }, title = "You and ${c.name}", sub = netText(net?.net ?: 0, c.name), end = { NetAmount(net?.net ?: 0) }, onClick = { onLedger(null, c.id) })
        }
    }
    Text("Quick split", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 18.dp))
}

private fun netText(net: Long, name: String?): String = when {
    net == 0L -> "All settled"
    net > 0 -> if (name != null) "$name owes you" else "You are owed"
    else -> if (name != null) "You owe $name" else "You owe"
}

@Composable
private fun NetAmount(net: Long) {
    if (net == 0L) return
    Text(rupees(kotlin.math.abs(net)), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = if (net > 0) ToolTint.GREEN.icon else ToolTint.ROSE.icon)
}

/** On a shared Shopping list: whose it is, who it's shared with, and what I can do. */
@Composable
fun SharedListHeader(info: Spaces.Info, canEdit: Boolean) {
    val cs = MaterialTheme.colorScheme
    val g = info.groups.firstOrNull()?.let { People.group(it) }
    val who = People.spaceFor(info.kind, info.list)?.audience.orEmpty()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerLowest).padding(14.dp),
    ) {
        if (g != null) GroupTile(g, 30) else SpaceTile(info.kind)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (g != null) "Shared with ${g.name}" else if (info.mine) "Shared with " + who.joinToString(", ") { it.name } else "Shared with you",
                fontSize = 15.sp, color = cs.onSurface,
            )
            Text(
                (if (info.mine) "Your list" else "${info.ownerName}'s list") + " · " + if (canEdit) "everyone can add and tick" else "you can only view it",
                fontSize = 12.5.sp, color = cs.onSurfaceVariant,
            )
        }
        if (!info.mine) RoleChip(info.role)
    }
}
