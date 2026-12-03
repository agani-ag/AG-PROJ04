package com.agani.syncup.wellbeing

import android.content.Context
import com.agani.syncup.forest.FDays
import com.agani.syncup.sync.SyncType
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** One logged day: flow (CycleMath.NONE…HEAVY), symptoms, a short note. */
internal data class CycleDay(val day: Int, val flow: Int, val symptoms: List<String>, val note: String)

/** Something kept in stock (pads, tampons…), how many are left, and when to say it's low (0 = never). */
internal data class CycleStock(val id: String, val name: String, val count: Int, val low: Int) {
    val isLow: Boolean get() = low > 0 && count <= low
}

/**
 * Cycle's settings.
 * [forOther]: kept for someone the person looks after ([name]); [hint]: the usual cycle they think they have (0 = not
 * given); [periodLen]: usual period length; [discreet]: notifications never mention periods (on by default).
 */
internal data class CycleSettings(
    val forOther: Boolean = false,
    val name: String = "",
    val hint: Int = 0,
    val periodLen: Int = CycleMath.DEFAULT_PERIOD,
    val remind: Boolean = true,
    val time: Int = 8 * 60,
    val discreet: Boolean = true,
) {
    fun json(): JSONObject = JSONObject().put("for_other", forOther).put("name", name).put("hint", hint)
        .put("period", periodLen).put("remind", remind).put("time", time).put("discreet", discreet)

    companion object {
        fun of(o: JSONObject) = CycleSettings(
            o.optBoolean("for_other"), o.optString("name"), o.optInt("hint"), o.optInt("period", CycleMath.DEFAULT_PERIOD),
            o.optBoolean("remind", true), o.optInt("time", 8 * 60), o.optBoolean("discreet", true),
        )
    }
}

/**
 * Tools → Cycle (user, 2 Dec 2026): the period diary from SyncHub's Hibiscus, now on the phone. Days and stock live in
 * a small file here; signed in with Wellbeing sync on, they reach the person's other phones (kinds "cycleday" and
 * "cyclestock") — the admin only ever sees a count. Predictions: [CycleMath]. One daily reminder, only when there's
 * something to say; discreet by default, so the lock screen never shows period words.
 */
object Cycle {
    internal const val KIND_DAY = "cycleday"
    internal const val KIND_STOCK = "cyclestock"
    internal val items = WellItems("cycle.json")
    private lateinit var app: Context

    internal val version: Long get() = items.version

    /** The ten symptoms a day can have, as Hibiscus had them. */
    internal val SYMPTOMS = listOf(
        "cramps" to "Cramps", "headache" to "Headache", "bloating" to "Bloating", "tired" to "Tiredness",
        "backache" to "Backache", "nausea" to "Nausea", "tender" to "Tender breasts", "moods" to "Mood swings",
        "acne" to "Acne", "cravings" to "Cravings",
    )

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        items.init(app)
        val s = WellSync("cycle", SyncType.CYCLE, listOf(KIND_DAY, KIND_STOCK), items)
        s.attach(app)
        items.sync = s
        items.onRemote = { schedule(app) }
    }

    internal val settings: CycleSettings get() = CycleSettings.of(items.settings(KIND_DAY))

    internal fun changeSettings(s: CycleSettings) {
        items.putSettings(KIND_DAY, s.json())
        schedule(app)
    }

    // ------------------------------------------------------------------ days
    internal fun days(): Map<Int, CycleDay> = items.items(KIND_DAY).mapNotNull { it ->
        val day = it.key.toIntOrNull() ?: return@mapNotNull null
        day to CycleDay(day, it.data.optInt("flow").coerceIn(0, 4), it.data.optJSONArray("sym").strings(), it.data.optString("note"))
    }.toMap()

    internal fun day(day: Int): CycleDay? = days()[day]

    /** Save a day (nothing on it = the day is cleared). Days after today can't be logged. */
    internal fun setDay(day: Int, flow: Int, symptoms: List<String>, note: String) {
        if (day > FDays.today()) return
        if (flow == CycleMath.NONE && symptoms.isEmpty() && note.isBlank()) {
            items.delete(KIND_DAY, day.toString())
        } else {
            items.put(KIND_DAY, day.toString(), JSONObject().put("flow", flow).put("sym", JSONArray(symptoms)).put("note", note.trim().take(300)))
        }
        schedule(app)
    }

    /** Log [count] days of [flow] from [first] (a period that started then), up to today. */
    internal fun logPeriod(first: Int, count: Int, flow: Int) {
        for (i in 0 until count.coerceIn(1, 15)) {
            val d = FDays.add(first, i)
            if (d > FDays.today()) break
            val old = day(d)
            setDay(d, flow, old?.symptoms.orEmpty(), old?.note.orEmpty())
        }
    }

    /** Where things stand today. */
    internal fun state(): CycleMath.State {
        val s = settings
        val flows = days().values.associate { CycleMath.epoch(it.day) to it.flow }
        return CycleMath.state(flows, CycleMath.epoch(FDays.today()), s.hint, s.periodLen)
    }

    internal fun flowsByEpoch(): Map<Int, Int> = days().values.associate { CycleMath.epoch(it.day) to it.flow }

    // ------------------------------------------------------------------ stock
    internal fun stocks(): List<CycleStock> = items.items(KIND_STOCK).map {
        CycleStock(it.key, it.data.optString("name"), it.data.optInt("count"), it.data.optInt("low"))
    }.sortedBy { it.name.lowercase() }

    internal fun saveStock(id: String?, name: String, count: Int, low: Int) {
        val key = id ?: ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        items.put(KIND_STOCK, key, JSONObject().put("name", name.trim().take(40)).put("count", count.coerceIn(0, 999)).put("low", low.coerceIn(0, 99)))
    }

    internal fun addToStock(s: CycleStock, delta: Int) = saveStock(s.id, s.name, s.count + delta, s.low)

    internal fun removeStock(s: CycleStock) = items.delete(KIND_STOCK, s.id)

    // ------------------------------------------------------------------ the daily reminder
    fun schedule(context: Context) {
        val ctx = context.applicationContext
        if (!::app.isInitialized) init(ctx)
        Wellbeing.cancelAlarm(ctx, Wellbeing.A_CYCLE_REMIND, Wellbeing.REQ_CYCLE)
        val s = settings
        if (!s.remind || days().isEmpty() && stocks().isEmpty()) return
        Wellbeing.alarm(ctx, Wellbeing.A_CYCLE_REMIND, Wellbeing.REQ_CYCLE, Wellbeing.nextAt(s.time))
    }

    /** What today's reminder would say (null = nothing worth a notification). [discreet]: no period words. */
    internal fun reminderText(s: CycleSettings, state: CycleMath.State, stocks: List<CycleStock>, loggedToday: Boolean): String? {
        val whose = if (s.forOther && s.name.isNotBlank()) "${s.name}'s" else "Your"
        val until = state.daysUntil
        val news = when {
            state.runningNow && !loggedToday -> "Day ${state.cycleDay} of ${if (s.forOther && s.name.isNotBlank()) "${s.name}'s" else "your"} period — note today's flow."
            state.lateBy in 1..3 -> "$whose period is ${state.lateBy} day${if (state.lateBy == 1) "" else "s"} late."
            until == 0 -> "$whose period may start today."
            until != null && until in 1..2 -> "$whose period may start in $until day${if (until == 1) "" else "s"}."
            else -> null
        }
        val low = stocks.filter { it.isLow }.takeIf { it.isNotEmpty() }?.let { list ->
            "Running low: " + list.joinToString(", ") { "${it.name} (${it.count})" } + "."
        }
        val text = listOfNotNull(news, low).joinToString(" ").takeIf { it.isNotBlank() } ?: return null
        return if (s.discreet) "A note from Cycle for today. Tap to see it." else text
    }

    internal fun remind(ctx: Context) {
        val s = settings
        if (s.remind && !Wellbeing.quietNow(ctx)) {
            reminderText(s, state(), stocks(), day(FDays.today()) != null)?.let { text ->
                Wellbeing.notify(
                    ctx, Wellbeing.CH_CYCLE, Wellbeing.ID_CYCLE, if (s.discreet) "SyncUp" else "Cycle", text,
                    Wellbeing.open(ctx, "CYCLE", Wellbeing.ID_CYCLE, "today"), 0xFFE11D48,
                )
            }
        }
        schedule(ctx)
    }
}
