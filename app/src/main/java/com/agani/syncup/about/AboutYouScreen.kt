package com.agani.syncup.about

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.music.ToolTopBar
import kotlinx.coroutines.launch
import java.util.Calendar

private val MONTHS = arrayOf("January", "February", "March", "April", "May", "June", "July", "August", "September",
    "October", "November", "December")

/** "15 July 1994" for "1994-07-15". */
fun dobText(dob: String): String {
    val p = dob.split("-").mapNotNull { it.toIntOrNull() }
    return if (p.size == 3) "${p[2]} ${MONTHS[(p[1] - 1).coerceIn(0, 11)]} ${p[0]}" else dob
}

/** "15 July 1994 · 32 years" — the date with the age it makes today (user, 3 Dec 2026). */
fun dobWithAge(dob: String): String {
    val age = AboutYou.ageOf(dob) ?: return dobText(dob)
    return "${dobText(dob)} · $age ${if (age == 1) "year" else "years"}"
}

fun genderText(g: String): String = when (g) {
    AboutYou.FEMALE -> "Female"
    AboutYou.MALE -> "Male"
    AboutYou.OTHER -> "Other"
    else -> "Not set"
}

/**
 * Shows [content] once what [tool] needs is known: the date of birth (Pesu, Cycle) and gender (Cycle, [needGender]).
 * Until then: a short page asking for it, saying why.
 */
@Composable
fun AboutYouGate(tool: String, needGender: Boolean, why: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    remember { AboutYou.init(context) }
    if (AboutYou.dob != null && (!needGender || AboutYou.gender.isNotBlank())) content()
    else AboutYouForm(tool, needGender, why, onBack)
}

/** Settings → About you: the date of birth and gender Pesu and Cycle use — both can be changed any time. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AboutYouSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    remember { AboutYou.init(context) }
    var error by remember { mutableStateOf<String?>(null) }
    val dob = AboutYou.dob
    fun save(newDob: String?, newGender: String?) {
        error = null
        scope.launch { error = AboutYou.save(context, newDob, newGender) }
    }
    fun pickDate() {
        val now = Calendar.getInstance()
        val start = dob?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: listOf(2000, 1, 1)
        DatePickerDialog(context, { _, y, m, d -> save("%04d-%02d-%02d".format(y, m + 1, d), null) }, start[0], start[1] - 1, start[2]).apply {
            datePicker.maxDate = now.timeInMillis
            datePicker.minDate = Calendar.getInstance().apply { set(now.get(Calendar.YEAR) - 120, 0, 1) }.timeInMillis
            setTitle("Date of birth")
        }.show()
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("About you", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Talk uses your date of birth (it's for people 18 or over), and Cycle uses your gender and age.",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))

            Text("Date of birth", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dob?.let { dobWithAge(it) } ?: "Not added", fontSize = 16.sp, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { pickDate() }) { Text(if (dob == null) "Add" else "Change") }
            }

            Text("Gender", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AboutYou.FEMALE, AboutYou.MALE, AboutYou.OTHER).forEach { g ->
                    FilterChip(selected = AboutYou.gender == g, onClick = { if (AboutYou.gender != g) save(null, g) }, label = { Text(genderText(g)) })
                }
            }
            if (AboutYou.gender == AboutYou.MALE) Text("Cycle is a diary for someone you care for.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp))

            Text(if (AboutYou.signedIn) "Saved with your SyncUp account." else "Kept on this phone only.",
                fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp))
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

@Composable
private fun AboutYouForm(tool: String, needGender: Boolean, why: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val savedDob = AboutYou.dob
    var dob by rememberSaveable { mutableStateOf(savedDob) }
    var gender by rememberSaveable { mutableStateOf(AboutYou.gender) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = dob != null && (!needGender || gender.isNotBlank())

    fun pickDate() {
        val now = Calendar.getInstance()
        val start = dob?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: listOf(2000, 1, 1)
        DatePickerDialog(context, { _, y, m, d -> dob = "%04d-%02d-%02d".format(y, m + 1, d); error = null }, start[0], start[1] - 1, start[2]).apply {
            datePicker.maxDate = now.timeInMillis
            datePicker.minDate = Calendar.getInstance().apply { set(now.get(Calendar.YEAR) - 120, 0, 1) }.timeInMillis
            setTitle("Date of birth")
        }.show()
    }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar(tool, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp)) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(cs.primaryContainer).align(Alignment.CenterHorizontally), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PersonOutline, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(32.dp))
            }
            Text("A little about you", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
            Text(why, fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))

            Text("Date of birth", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 24.dp, bottom = 6.dp))
            OutlinedButton(onClick = { pickDate() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Rounded.Cake, null, modifier = Modifier.size(18.dp))
                Text(dob?.let { "  " + dobWithAge(it) } ?: "  Choose your date of birth", fontSize = 16.sp)
            }
            Text("You can change it any time in Settings → About you.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp))

            if (needGender) {
                Text("Gender", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(AboutYou.FEMALE, AboutYou.MALE, AboutYou.OTHER).forEach { g ->
                        FilterChip(selected = gender == g, onClick = { gender = g; error = null }, label = { Text(genderText(g)) })
                    }
                }
                if (gender == AboutYou.MALE) Text("Cycle will be a diary for someone you care for.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }

            Text(if (AboutYou.signedIn) "Saved with your SyncUp account." else "Kept on this phone only.",
                fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp))
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                enabled = ready && !busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        error = AboutYou.save(context, dob.takeIf { it != savedDob }, gender.takeIf { needGender && it.isNotBlank() })
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Continue") }
        }
    }
}
