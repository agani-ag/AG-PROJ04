package com.agani.syncup.wellbeing

import androidx.compose.animation.togetherWith
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import android.app.DatePickerDialog
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Share
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.about.AboutYou
import com.agani.syncup.about.AboutYouGate
import com.agani.syncup.about.dobText
import com.agani.syncup.about.genderText
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.forest.FDays
import com.agani.syncup.wellbeing.CycleMath.Mark
import com.agani.syncup.wellbeing.CycleMath.Phase
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable internal fun cycleTint() = wTint(0xFFE11D48, 0xFFFDA4AF, 0xFFFFE4E6, 0xFF3A1219)
@Composable private fun fertileTint() = wTint(0xFF15803D, 0xFF86EFAC, 0xFFDCFCE7, 0xFF0F2A18)

private val MONTHS = arrayOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val FLOWS = listOf(CycleMath.NONE to "None", CycleMath.SPOTTING to "Spotting", CycleMath.LIGHT to "Light", CycleMath.MEDIUM to "Medium", CycleMath.HEAVY to "Heavy")

/** "4 Dec" for an epoch day. */
private fun dayText(epochDay: Int): String {
    val d = CycleMath.ymd(epochDay)
    return "${d % 100} ${MONTHS[d / 100 % 100 - 1].take(3)}"
}

private fun phaseText(p: Phase): String? = when (p) {
    Phase.PERIOD -> "Period"
    Phase.FOLLICULAR -> "Building up"
    Phase.FERTILE -> "Fertile window"
    Phase.OVULATION -> "Likely ovulation"
    Phase.LUTEAL -> "Winding down"
    Phase.LATE -> "Running late"
    Phase.NONE -> null
}

/**
 * Tools → Cycle: where things stand, the month with logged, expected, fertile and ovulation days, logging a day or a
 * whole period, averages, and stock. [start] "today" (from the reminder) opens today's day sheet.
 */
@Composable
fun CycleScreen(onBack: () -> Unit, start: String? = null, onStartUsed: () -> Unit = {}) {
    // Date of birth and gender first (user, 2 Dec 2026): no Cycle without a gender — male = a loved one's diary.
    AboutYouGate("Cycle", needGender = true,
        why = "Your gender tells Cycle whether the diary is yours or for someone you care for, and your date of birth " +
            "gives tips that fit your age.",
        onBack = onBack) { CycleMain(onBack, start, onStartUsed) }
}

/** Tips that fit the age of the person whose diary it is (their own diary only). */
private fun ageTip(age: Int): String? = when {
    age < 18 -> "In the first years, cycles are often irregular. Predictions get better as you log more."
    age in 40..55 -> "From your 40s, cycles can start to change. Log what you notice, and talk to a doctor about big changes."
    age > 55 -> "After menopause, any bleeding is worth checking with a doctor."
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CycleMain(onBack: () -> Unit, start: String?, onStartUsed: () -> Unit) {
    val context = LocalContext.current
    remember {
        Cycle.init(context)
        com.agani.syncup.people.People.init(context)
    }
    // A man's Cycle is always for someone he cares for.
    LaunchedEffect(AboutYou.gender) {
        if (AboutYou.gender == AboutYou.MALE && !Cycle.settings.forOther) Cycle.changeSettings(Cycle.settings.copy(forOther = true))
    }
    // Opening Cycle fetches what's new — a diary someone shares with me too.
    LaunchedEffect(Unit) { com.agani.syncup.sync.ItemSync.forType(com.agani.syncup.sync.SyncType.CYCLE)?.syncNow() }
    @Suppress("UNUSED_VARIABLE") val v = Cycle.version  // redraw on every change
    @Suppress("UNUSED_VARIABLE") val sv = CycleShared.version
    val cs = MaterialTheme.colorScheme
    val tint = cycleTint()
    val s = Cycle.settings
    val st = Cycle.state()
    val flows = Cycle.flowsByEpoch()
    val today = CycleMath.epoch(FDays.today())
    val who = if (s.forOther && s.name.isNotBlank()) s.name else null
    // Diaries others share with me (People): a switch at the top picks one of them or my own. Nothing merges.
    val shared = CycleShared.diaries()
    var view by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(shared.map { it.id }) { if (view != 0L && shared.none { it.id == view }) view = 0L }
    val showing = shared.firstOrNull { it.id == view }

    var sheetDay by remember { mutableStateOf<Int?>(null) }
    var sharedDay by remember { mutableStateOf<Int?>(null) }
    var logPeriod by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    var shopOpen by remember { mutableStateOf(false) }
    var stockEdit by remember { mutableStateOf<CycleStock?>(null) }
    var stockNew by remember { mutableStateOf(false) }
    LaunchedEffect(start) {
        when {
            start == "today" -> { sheetDay = FDays.today(); onStartUsed() }
            start != null && start.startsWith("shared:") -> { start.removePrefix("shared:").toLongOrNull()?.let { view = it }; onStartUsed() }
        }
    }

    val title = when {
        showing != null -> "Cycle · ${showing.name}'s"
        who != null -> "Cycle · $who"
        else -> "Cycle"
    }
    WellPage(title, onBack, actions = {
        if (showing == null) {
            BarIcon(Icons.Rounded.Share, "Share Cycle") { shareOpen = true }
            BarIcon(Icons.Rounded.Settings, "Cycle settings") { settingsOpen = true }
        }
    }) {
        if (shared.isNotEmpty()) {
            Choices(
                listOf(0L) + shared.map { it.id }, view,
                { id -> if (id == 0L) (if (s.forOther) "My notes" else "My diary") else "${shared.firstOrNull { it.id == id }?.name ?: "Shared"}'s (shared)" },
                tint, { view = it }, Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
        }
        if (showing != null) {
            SharedDiary(showing, onDay = { sharedDay = it }, onLeft = { view = 0L })
        } else {
        // ---- where things stand
        StatusCard(st, who, s.hint, own = true, tip = AboutYou.age?.takeIf { !s.forOther }?.let { ageTip(it) })
        // Who sees my diary (People → Share).
        val audience = com.agani.syncup.people.People.spaceFor("cycle", "cycle")?.audience.orEmpty()
        if (audience.isNotEmpty()) Hint(
            "Shared with " + audience.joinToString(" · ") { "${it.name} (${if (it.role == "all") "everything" else "dates only"})" },
            Modifier.padding(top = 8.dp).clickable { shareOpen = true },
        )
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            BigButton("Log today", { sheetDay = FDays.today() }, Modifier.weight(1f), icon = Icons.Rounded.EditNote, color = tint.accent, textColor = Color.White)
        }
        TextButton(onClick = { logPeriod = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Log a whole period") }

        // ---- the month
        Lab("Calendar")
        MonthCard(st, flows, today) { day ->
            if (day > FDays.today()) Toast.makeText(context, "Days up to today can be logged.", Toast.LENGTH_SHORT).show()
            else sheetDay = day
        }

        Lab("Averages")
        Stats(
            "Usual cycle" to "${st.cycleLen} days",
            "Period" to "${st.periodLen} days",
            "Logged" to "${st.periods.size} period${if (st.periods.size == 1) "" else "s"}",
        )

        // ---- stock
        Lab("Stock")
        val stocks = Cycle.stocks()
        WCard {
            if (stocks.isEmpty()) Hint("Keep count of pads or anything else you use, and get told when it's running low.", Modifier.padding(16.dp))
            stocks.forEach { item ->
                Box(Modifier.clickable { stockEdit = item }) {
                    PlusMinusLine(
                        item.name, item.count.toString(),
                        onMinus = { if (item.count > 0) Cycle.addToStock(item, -1) }, onPlus = { Cycle.addToStock(item, 1) },
                        sub = if (item.isLow) "Running low" else if (item.low > 0) "Low at ${item.low}" else null,
                    )
                }
            }
            Row {
                TextButton(onClick = { stockNew = true }, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add an item")
                }
                // Running low: onto a shopping list she picks (her tap, never automatic).
                if (stocks.any { it.isLow }) TextButton(onClick = { shopOpen = true }, modifier = Modifier.padding(bottom = 4.dp)) {
                    Icon(Icons.Rounded.ShoppingCart, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add to a shopping list")
                }
            }
        }
        Hint(
            "Predictions are estimates from what you log — not medical advice, and not a way to prevent pregnancy.",
            Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), center = true,
        )
        }
    }

    sheetDay?.let { d -> DaySheet(d, onDismiss = { sheetDay = null }) }
    sharedDay?.let { d -> showing?.let { sd -> SharedDaySheet(sd, d, onDismiss = { sharedDay = null }) } }
    if (logPeriod) PeriodSheet(s.periodLen, onDismiss = { logPeriod = false })
    if (settingsOpen) SettingsSheet(s, onDismiss = { settingsOpen = false })
    if (shareOpen) ShareSheet(onDismiss = { shareOpen = false })
    if (shopOpen) ShopPickDialog(onDismiss = { shopOpen = false })
    if (stockNew || stockEdit != null) StockDialog(stockEdit, onDismiss = { stockNew = false; stockEdit = null })
}

/** Where things stand: the next period (or today's day of it), the phase, the cycle line and a tip. [own]: my own diary. */
@Composable
private fun StatusCard(st: CycleMath.State, who: String?, hint: Int, own: Boolean, tip: String? = null) {
    val cs = MaterialTheme.colorScheme
    val tint = cycleTint()
    WCard(Modifier.padding(top = 4.dp)) {
        Column(Modifier.padding(18.dp)) {
            val whose = if (who != null) "$who's" else "Your"
            val (title, sub) = when {
                st.last == null -> (if (own) "Log a period to begin" else "Nothing shared yet") to
                    (if (own) "Predictions start from the first period you log." else "Predictions show once a period is logged.")
                st.runningNow -> "Day ${st.cycleDay} of ${whose.lowercase().let { if (who != null) "$who's" else it }} period" to
                    "Next one around ${dayText(st.last!!.start + st.cycleLen)}"
                st.lateBy > 0 -> "${st.lateBy} day${if (st.lateBy == 1) "" else "s"} late" to "$whose period was expected on ${dayText(st.next!!)}"
                st.daysUntil == 0 -> "Period may start today" to "Expected ${dayText(st.next!!)}"
                else -> "Next period in ${st.daysUntil} day${if (st.daysUntil == 1) "" else "s"}" to
                    "Around ${dayText(st.next!!)} · cycle day ${st.cycleDay} of ~${st.cycleLen}"
            }
            Text(title, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = tint.accent)
            Text(sub, fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            phaseText(st.phase)?.let { p ->
                Text(p, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = tint.accent,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).background(tint.container).padding(horizontal = 10.dp, vertical = 4.dp))
            }
            if (st.cycleDay != null) CycleLine(st, tint, fertileTint())
            if (st.last != null && !st.measured) Hint(
                "Using ${if (hint > 0) "${if (own) "your" else "their"} usual $hint" else "28"} days until two periods are logged.",
                Modifier.padding(top = 10.dp),
            )
            tip?.let { Hint(it, Modifier.padding(top = 8.dp)) }
        }
    }
}

// ============================================================================ a diary shared with me (People)
/**
 * Someone's diary they share with me, read-only: where things stand, the month, averages, and (Everything) their
 * stock. "Dates only" has the days and predictions without flow, how it felt or notes. Below: the heads-up on this
 * phone (off by default) and leaving it.
 */
@Composable
private fun ColumnScope.SharedDiary(d: CycleShared.Diary, onDay: (Int) -> Unit, onLeft: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = CycleShared.state(d.id)
    val flows = CycleShared.flowsByEpoch(d.id)
    var timeOpen by remember { mutableStateOf(false) }
    var leave by remember { mutableStateOf(false) }
    StatusCard(st, d.name, CycleShared.hint(d.id), own = false)
    Hint(
        if (d.datesOnly) "${d.name} shares the days and predictions — not the flow, how it felt or notes. Read only."
        else "${d.name} shares everything in this diary with you. Read only.",
        Modifier.padding(top = 8.dp),
    )
    val sync = com.agani.syncup.sync.ItemSync.forType(com.agani.syncup.sync.SyncType.CYCLE)
    if (!CycleShared.hasData(d.id) && sync?.active != true) {
        Hint("Turn on Cycle in Settings → Sync to see it here.", Modifier.padding(top = 4.dp))
    }

    Lab("Calendar")
    MonthCard(st, flows, CycleMath.epoch(FDays.today())) { day -> if (day <= FDays.today()) onDay(day) }

    Lab("Averages")
    Stats(
        "Usual cycle" to "${st.cycleLen} days",
        "Period" to "${st.periodLen} days",
        "Logged" to "${st.periods.size} period${if (st.periods.size == 1) "" else "s"}",
    )

    if (!d.datesOnly) {
        val stocks = CycleShared.stocks(d.id)
        if (stocks.isNotEmpty()) {
            Lab("Their stock")
            WCard {
                stocks.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(item.name, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text(
                            if (item.isLow) "${item.count} · running low" else item.count.toString(), fontSize = 14.sp,
                            color = if (item.isLow) cycleTint().accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    // A heads-up before it starts: this phone only, off by default, never period words.
    Lab("Heads-up")
    WCard {
        val on = CycleShared.headsUp(d.id)
        SwitchLine("A quiet heads-up", "“${d.name}: 2 days to go” — nothing else on the lock screen", on, { CycleShared.setHeadsUp(d.id, it) })
        if (on) TimeLine("At", CycleShared.headsUpTime(d.id), { timeOpen = true })
    }
    TextButton(onClick = { leave = true }, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)) {
        Text("Stop seeing ${d.name}'s diary", color = MaterialTheme.colorScheme.error)
    }
    Hint(
        "Predictions are estimates from what's logged — not medical advice, and not a way to prevent pregnancy.",
        Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), center = true,
    )

    if (timeOpen) TimeDialog("Heads-up at", CycleShared.headsUpTime(d.id), { CycleShared.setHeadsUp(d.id, true, it); timeOpen = false }, { timeOpen = false })
    if (leave) AlertDialog(
        onDismissRequest = { leave = false },
        title = { Text("Stop seeing ${d.name}'s diary?") },
        text = { Text("It leaves this phone now. ${d.name} can share it with you again.") },
        confirmButton = {
            TextButton(onClick = {
                leave = false
                scope.launch {
                    val err = com.agani.syncup.people.People.leaveSpace(context, d.id)
                    if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                    else {
                        CycleShared.drop(d.id)
                        onLeft()
                    }
                }
            }) { Text("Stop", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { leave = false }) { Text("Cancel") } },
    )
}

/** A day of a shared diary, read-only: Dates only says whether it was a period day; Everything shows it all. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SharedDaySheet(d: CycleShared.Diary, day: Int, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val logged = CycleShared.days(d.id)[day]
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLowest) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(if (day == FDays.today()) "Today" else "${day % 100} ${MONTHS[day / 100 % 100 - 1]}", fontSize = 18.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp))
            when {
                logged == null || (d.datesOnly && logged.flow == CycleMath.NONE) ->
                    Hint("Nothing logged on this day.", Modifier.padding(top = 8.dp))
                d.datesOnly -> Hint("A period day.", Modifier.padding(top = 8.dp))
                else -> {
                    SheetLab("Flow")
                    Text(FLOWS.firstOrNull { it.first == logged.flow }?.second ?: "None", fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp))
                    if (logged.symptoms.isNotEmpty()) {
                        SheetLab("How it felt")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 20.dp)) {
                            logged.symptoms.forEach { key ->
                                FilterChip(selected = true, onClick = {}, enabled = false,
                                    label = { Text(Cycle.SYMPTOMS.firstOrNull { it.first == key }?.second ?: key) })
                            }
                        }
                    }
                    if (logged.note.isNotBlank()) {
                        SheetLab("Note")
                        Text(logged.note, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp))
                    }
                }
            }
            Hint("Read only — ${d.name} keeps this diary.", Modifier.padding(top = 12.dp))
        }
    }
}

// ============================================================================ sharing my diary (People)
/**
 * Share my Cycle with connections only, never groups (user, 3 Dec 2026): each one Not shared / Dates only / Everything,
 * read-only for them. Saving sends the whole set; none left = stop sharing (it leaves their phones at once).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val tint = cycleTint()
    val people = com.agani.syncup.people.People
    val signedIn = remember { com.agani.syncup.data.TokenStore(context).token() != null }
    var loading by remember { mutableStateOf(signedIn) }
    val roles = remember { androidx.compose.runtime.mutableStateMapOf<Long, String>() }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!signedIn) return@LaunchedEffect
        people.refresh(context)
        roles.clear()
        people.spaceFor("cycle", "cycle")?.shares.orEmpty().forEach { s ->
            if (s.account != null && s.via == null && s.group == null) roles[s.account] = s.role
        }
        loading = false
    }
    val conns = people.connections
    val wasShared = people.spaceFor("cycle", "cycle") != null
    val syncOn = com.agani.syncup.sync.ItemSync.forType(com.agani.syncup.sync.SyncType.CYCLE)?.active == true
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = cs.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("Share your Cycle", fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp))
            Hint(
                "Only with people you're connected with, never a group. Dates only: the period days and predictions. " +
                    "Everything: also the flow, how it felt, notes and stock. They can only read it — stop any time.",
                Modifier.padding(top = 4.dp),
            )
            when {
                !signedIn -> Hint("Sign in, then connect with someone in Settings → People first.", Modifier.padding(top = 12.dp))
                loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), color = tint.accent)
                conns.isEmpty() -> Hint("Connect with someone in Settings → People first.", Modifier.padding(top = 12.dp))
                else -> {
                    if (!syncOn) Hint("Cycle's sync is off in Settings → Sync — turn it on so your diary reaches them.", Modifier.padding(top = 8.dp))
                    conns.forEach { c ->
                        SheetLab(if (c.label.isNotBlank()) "${c.name} · ${c.label}" else c.name)
                        Choices(listOf("none", "dates", "all"), roles[c.account] ?: "none",
                            { mapOf("none" to "Not shared", "dates" to "Dates only", "all" to "Everything")[it]!! }, tint,
                            { r -> if (r == "none") roles.remove(c.account) else roles[c.account] = r })
                    }
                    BigButton(if (saving) "Saving…" else "Save", {
                        if (saving) return@BigButton
                        saving = true
                        scope.launch {
                            val shares = roles.filter { it.value != "none" }.map { (id, r) -> com.agani.syncup.people.ShareDto(account = id, role = r) }
                            val err = people.share(context, "cycle", "cycle", "Cycle", null, shares)
                            saving = false
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            else {
                                Toast.makeText(context, if (shares.isEmpty()) "Cycle isn't shared now." else "Shared.", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                        }
                    }, Modifier.padding(top = 18.dp), color = tint.accent, textColor = Color.White, enabled = !saving)
                    if (wasShared) TextButton(onClick = {
                        if (saving) return@TextButton
                        saving = true
                        scope.launch {
                            val err = people.share(context, "cycle", "cycle", "Cycle", null, emptyList())
                            saving = false
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            else { Toast.makeText(context, "Cycle isn't shared now.", Toast.LENGTH_SHORT).show(); onDismiss() }
                        }
                    }, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) {
                        Text("Stop sharing with everyone", color = cs.error)
                    }
                }
            }
        }
    }
}

/** Running low → a Shopping list she picks (hers, or one shared with her that she can add to). */
@Composable
private fun ShopPickDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    remember { com.agani.syncup.shopping.ShoppingStore.init(context) }
    val lists = com.agani.syncup.shopping.ShoppingStore.lists.filter { com.agani.syncup.people.Spaces.canEdit(it.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to a shopping list") },
        text = {
            Column {
                if (lists.isEmpty()) Text("Make a list in Shopping first.")
                lists.forEach { l ->
                    val sp = com.agani.syncup.people.Spaces.forList("shoplist", l.id)
                    val sub = when {
                        sp == null -> null
                        sp.mine -> "Shared"
                        else -> "${sp.ownerName}'s"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            val n = Cycle.addLowToShopping(context, l.id)
                            Toast.makeText(context, "Added $n to ${l.name}.", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }.padding(vertical = 12.dp, horizontal = 4.dp),
                    ) {
                        Icon(Icons.Rounded.ShoppingCart, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(l.name, fontSize = 15.sp)
                            if (sub != null) Text(sub, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ============================================================================ the cycle line
/**
 * The cycle as a line, one slot per day (user, 3 Dec 2026: the bar "looks like nothing"): the period days, the fertile
 * days and ovulation in the calendar's colours, today marked, and the days written on it — "Today · day 16" above,
 * "Day 1", "Ovulation ~day 14" and "Next ~day 29" under. Late: the line runs on to today.
 */
@Composable
private fun CycleLine(st: CycleMath.State, tint: WTint, green: WTint) {
    val cs = MaterialTheme.colorScheme
    val day = st.cycleDay ?: return
    val len = maxOf(st.cycleLen, day)
    val ov = st.ovulationDay
    val fertile = (ov - 5).coerceAtLeast(1)..minOf(ov + 1, len)
    val period = 1..minOf(st.periodLen, len)
    // Where a day's slot sits along the line (0 = the first slot's middle … 1 = the last's).
    fun at(d: Int) = ((d - 0.5f) / len).coerceIn(0f, 1f)
    fun bias(d: Int) = androidx.compose.ui.BiasAlignment(at(d) * 2f - 1f, 0f)
    val late = st.lateBy > 0
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().clearAndSetSemantics {
            contentDescription = "Cycle day $day of about ${st.cycleLen}. Period days ${period.first} to ${period.last}, " +
                "fertile days ${fertile.first} to ${fertile.last}, ovulation around day $ov."
        },
    ) {
        Box(Modifier.fillMaxWidth()) {
            Text(if (late) "Today · day $day (late)" else "Today · day $day", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = tint.accent, modifier = Modifier.align(bias(day)))
        }
        androidx.compose.foundation.Canvas(Modifier.padding(top = 4.dp).fillMaxWidth().height(18.dp)) {
            val w = size.width
            val mid = size.height / 2
            val bar = 8.dp.toPx()
            fun x(d: Int) = w * (d - 1f) / len  // a slot's left edge
            fun seg(range: IntRange, color: Color) = drawRoundRect(
                color, topLeft = androidx.compose.ui.geometry.Offset(x(range.first), mid - bar / 2),
                size = androidx.compose.ui.geometry.Size(x(range.last + 1) - x(range.first), bar),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(bar / 2),
            )
            seg(1..len, cs.surfaceVariant)
            seg(fertile, green.container)
            seg(period, tint.accent)
            val r = 4.dp.toPx()
            drawCircle(green.accent, r, androidx.compose.ui.geometry.Offset(w * at(ov), mid))
            // Today: a ring on the line.
            val c = androidx.compose.ui.geometry.Offset(w * at(day), mid)
            drawCircle(cs.surface, 8.dp.toPx(), c)
            drawCircle(tint.accent, 8.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth()) {
            Text("Day 1", fontSize = 11.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterStart))
            Text("Ovulation ~day $ov", fontSize = 11.5.sp, color = green.accent, modifier = Modifier.align(bias(ov)))
            Text(if (late) "Day $len" else "Next ~day ${st.cycleLen + 1}", fontSize = 11.5.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

// ============================================================================ the month
@Composable
private fun MonthCard(st: CycleMath.State, flows: Map<Int, Int>, today: Int, onDay: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tint = cycleTint()
    val green = fertileTint()
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    val shown = remember(monthOffset) {
        Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, monthOffset) }
    }
    val y = shown.get(Calendar.YEAR)
    val m = shown.get(Calendar.MONTH) + 1
    // Swipe left = the next month, right = the one before (user, 3 Dec 2026), like the To-do calendar.
    val swipe = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    WCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp)) {
            Text("${MONTHS[m - 1]} $y", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 6.dp))
            BarIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", enabled = monthOffset > -24) { monthOffset-- }
            BarIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", enabled = monthOffset < 12) { monthOffset++ }
        }
        Row(Modifier.padding(horizontal = 10.dp)) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                Text(it, fontSize = 12.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        androidx.compose.animation.AnimatedContent(
            targetState = monthOffset,
            transitionSpec = {
                val forward = targetState > initialState
                (androidx.compose.animation.slideInHorizontally { w -> if (forward) w else -w } + androidx.compose.animation.fadeIn()) togetherWith
                    (androidx.compose.animation.slideOutHorizontally { w -> if (forward) -w else w } + androidx.compose.animation.fadeOut())
            },
            label = "month",
            modifier = Modifier.pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total <= -swipe && monthOffset < 12) monthOffset++
                        else if (total >= swipe && monthOffset > -24) monthOffset--
                        total = 0f
                    },
                    onDragCancel = { total = 0f },
                ) { change, amount ->
                    change.consume()
                    total += amount
                }
            },
        ) { offset ->
        val first = remember(offset) { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, offset) } }
        val gy = first.get(Calendar.YEAR)
        val gm = first.get(Calendar.MONTH) + 1
        val firstEpoch = CycleMath.epoch(gy * 10000 + gm * 100 + 1)
        val days = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val lead = first.get(Calendar.DAY_OF_WEEK) - 1  // weeks start on Sunday
        val cells = lead + days
        Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 8.dp)) {
            for (row in 0 until (cells + 6) / 7) {
                Row {
                    for (col in 0 until 7) {
                        val i = row * 7 + col - lead
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(3.dp), contentAlignment = Alignment.Center) {
                            if (i in 0 until days) {
                                val e = firstEpoch + i
                                val mark = st.mark(e, flows)
                                val (bg, fg, ring) = when (mark) {
                                    Mark.LOGGED -> Triple(tint.accent, Color.White, null)
                                    Mark.SPOTTING -> Triple(tint.container, tint.accent, null)
                                    Mark.EXPECTED -> Triple(tint.container, tint.accent, tint.accent.copy(alpha = .5f))
                                    Mark.OVULATION -> Triple(green.accent, Color.White, null)
                                    Mark.FERTILE -> Triple(green.container, green.accent, null)
                                    Mark.NONE -> Triple(Color.Transparent, if (e > today) cs.onSurfaceVariant else cs.onSurface, null)
                                }
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(bg)
                                        .then(if (ring != null) Modifier.border(1.5.dp, ring, CircleShape) else Modifier)
                                        .then(if (e == today) Modifier.border(2.dp, cs.onSurface, CircleShape) else Modifier)
                                        .clickable { onDay(CycleMath.ymd(e)) }
                                        .clearAndSetSemantics {
                                            // The marks are colours: say them too (screen readers, and checking it).
                                            contentDescription = "${i + 1} ${MONTHS[gm - 1]}" + (if (e == today) ", today" else "") + when (mark) {
                                                Mark.LOGGED -> ", period"
                                                Mark.SPOTTING -> ", spotting"
                                                Mark.EXPECTED -> ", expected period"
                                                Mark.OVULATION -> ", likely ovulation"
                                                Mark.FERTILE -> ", fertile"
                                                Mark.NONE -> ""
                                            }
                                            onClick { onDay(CycleMath.ymd(e)); true }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${i + 1}", fontSize = 14.sp, color = fg, fontWeight = if (e == today) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        // What the colours mean.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            Legend(tint.accent, "Period")
            Legend(tint.container, "Expected", ring = tint.accent)
            Legend(green.container, "Fertile")
            Legend(green.accent, "Ovulation")
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, ring: Color? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color).then(if (ring != null) Modifier.border(1.dp, ring, CircleShape) else Modifier))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ============================================================================ sheets
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DaySheet(day: Int, onDismiss: () -> Unit) {
    val tint = cycleTint()
    val old = remember(day) { Cycle.day(day) }
    var flow by remember { mutableIntStateOf(old?.flow ?: CycleMath.NONE) }
    val symptoms = remember { mutableStateListOf<String>().apply { addAll(old?.symptoms.orEmpty()) } }
    var note by remember { mutableStateOf(old?.note.orEmpty()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(if (day == FDays.today()) "Today" else "${day % 100} ${MONTHS[day / 100 % 100 - 1]}", fontSize = 18.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp))
            SheetLab("Flow")
            Choices(FLOWS.map { it.first }, flow, { f -> FLOWS.first { it.first == f }.second }, tint, { flow = it }, Modifier.padding(horizontal = 16.dp))
            SheetLab("How it feels")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 20.dp)) {
                Cycle.SYMPTOMS.forEach { (key, label) ->
                    FilterChip(selected = key in symptoms, onClick = { if (key in symptoms) symptoms.remove(key) else symptoms.add(key) },
                        label = { Text(label) })
                }
            }
            SheetLab("Note")
            OutlinedTextField(note, { if (it.length <= 300) note = it }, placeholder = { Text("Anything to remember") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), minLines = 2, maxLines = 4)
            BigButton("Save", {
                Cycle.setDay(day, flow, symptoms.toList(), note)
                onDismiss()
            }, Modifier.padding(top = 18.dp), color = tint.accent, textColor = Color.White)
            if (old != null) TextButton(onClick = { Cycle.setDay(day, CycleMath.NONE, emptyList(), ""); onDismiss() },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) {
                Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Clear this day")
            }
        }
    }
}

/** Log a period at once — its first day, how many days, and the flow — for one that already happened, too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodSheet(usual: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tint = cycleTint()
    var first by remember { mutableIntStateOf(FDays.today()) }
    var count by remember { mutableIntStateOf(usual.coerceIn(1, 10)) }
    var flow by remember { mutableIntStateOf(CycleMath.MEDIUM) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text("Log a period", fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp))
            TimeLineLike("First day", "${first % 100} ${MONTHS[first / 100 % 100 - 1]} ${first / 10000}", Icons.Rounded.CalendarMonth) {
                DatePickerDialog(context, { _, yy, mm, dd ->
                    val picked = yy * 10000 + (mm + 1) * 100 + dd
                    if (picked <= FDays.today()) first = picked
                }, first / 10000, first / 100 % 100 - 1, first % 100).apply {
                    datePicker.maxDate = System.currentTimeMillis()
                }.show()
            }
            PlusMinusLine("Days", count.toString(), onMinus = { if (count > 1) count-- }, onPlus = { if (count < 10) count++ })
            SheetLab("Flow")
            Choices(FLOWS.drop(1).map { it.first }, flow, { f -> FLOWS.first { it.first == f }.second }, tint, { flow = it }, Modifier.padding(horizontal = 16.dp))
            Hint("Days after today are left for you to log as they come.", Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp))
            BigButton("Log ${count} day${if (count == 1) "" else "s"}", {
                Cycle.logPeriod(first, count, flow)
                onDismiss()
            }, Modifier.padding(top = 16.dp), color = tint.accent, textColor = Color.White)
        }
    }
}

@Composable
private fun TimeLineLike(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp)) {
        Icon(icon, null, tint = cs.onSurfaceVariant)
        Text(title, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        Text(value, fontSize = 15.sp, color = cs.primary, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(s: CycleSettings, onDismiss: () -> Unit) {
    val tint = cycleTint()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cur by remember { mutableStateOf(s) }
    var timeOpen by remember { mutableStateOf(false) }
    fun save(next: CycleSettings) { cur = next; Cycle.changeSettings(next) }
    val male = AboutYou.gender == AboutYou.MALE
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("Cycle settings", fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp))
            SheetLab("Whose diary is this?")
            if (male) Text("Someone you care for", fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp))
            else Choices(listOf(false, true), cur.forOther, { if (it) "Someone I look after" else "Mine" }, tint, { save(cur.copy(forOther = it)) },
                Modifier.padding(horizontal = 16.dp))
            if (cur.forOther || male) OutlinedTextField(cur.name, { save(cur.copy(name = it.take(30))) }, label = { Text("Their name") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp))
            SheetLab("Until two periods are logged")
            PlusMinusLine("Usual cycle", if (cur.hint == 0) "Not set" else "${cur.hint} days",
                onMinus = { save(cur.copy(hint = if (cur.hint <= 21) 0 else cur.hint - 1)) },
                onPlus = { save(cur.copy(hint = if (cur.hint == 0) 28 else (cur.hint + 1).coerceAtMost(45))) })
            PlusMinusLine("Usual period", "${cur.periodLen} days",
                onMinus = { save(cur.copy(periodLen = (cur.periodLen - 1).coerceAtLeast(2))) },
                onPlus = { save(cur.copy(periodLen = (cur.periodLen + 1).coerceAtMost(10))) })
            SheetLab("Reminder")
            SwitchLine("Daily note", "Only when something's coming up, or stock is low", cur.remind, { save(cur.copy(remind = it)) })
            if (cur.remind) TimeLine("At", cur.time, { timeOpen = true })
            SwitchLine("Discreet", "The lock screen shows only “A note from Cycle”", cur.discreet, { save(cur.copy(discreet = it)) })
            SheetLab("About you")
            AboutYou.dob?.let { Text("Born ${com.agani.syncup.about.dobWithAge(it)}", fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
            Choices(listOf(AboutYou.FEMALE, AboutYou.MALE, AboutYou.OTHER), AboutYou.gender, { genderText(it) }, tint, { g ->
                scope.launch {
                    AboutYou.save(context, null, g)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                    if (g == AboutYou.MALE) save(cur.copy(forOther = true))
                }
            }, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        }
    }
    if (timeOpen) TimeDialog("Reminder time", cur.time, { save(cur.copy(time = it)); timeOpen = false }, { timeOpen = false })
}

@Composable
private fun StockDialog(item: CycleStock?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(item?.name.orEmpty()) }
    var count by remember { mutableStateOf(item?.count?.toString() ?: "") }
    var low by remember { mutableStateOf(item?.low?.toString() ?: "5") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item == null) "Add an item" else "Edit ${item.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, placeholder = { Text("Pads") }, singleLine = true)
                OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3) }, label = { Text("How many now") }, singleLine = true)
                OutlinedTextField(low, { low = it.filter(Char::isDigit).take(2) }, label = { Text("Tell me when it's down to (0 = never)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank()) Cycle.saveStock(item?.id, name, count.toIntOrNull() ?: 0, low.toIntOrNull() ?: 0)
                onDismiss()
            }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (item != null) TextButton(onClick = { Cycle.removeStock(item); onDismiss() }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
