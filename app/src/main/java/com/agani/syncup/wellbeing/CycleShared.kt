package com.agani.syncup.wellbeing

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.data.SyncChange
import com.agani.syncup.forest.FDays
import com.agani.syncup.people.Spaces
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Where someone else's shared diary goes (WellSync hands over a space's items, and drops them when it's gone). */
internal interface ForeignStore {
    fun apply(spaceId: Long, changes: List<SyncChange>)
    fun drop(spaceId: Long)
}

/**
 * Cycle diaries other people share with me (People, user 3 Dec 2026): kept apart from my own diary, one store per
 * shared list ("space"), read-only. The server sends "Dates only" days as flow 0/1 (no symptoms, notes or stock) and
 * "Everything" as they are. Stopping (theirs or mine) removes a diary from this phone at once ([drop]).
 *
 * Each diary can give a discreet heads-up before the next one starts — off by default, never period words:
 * "Priya: 2 days to go" ([headsUpText]); [Cycle.schedule] / [Cycle.remind] send it.
 */
internal object CycleShared : ForeignStore {
    private const val FILE = "cycle_shared.json"
    private const val PREFS = "cycle_shared"
    private lateinit var app: Context
    private val lock = Any()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    private class Entry(val data: JSONObject, val updatedMs: Long)

    /** space id → "kind/key" → entry. */
    private val all = HashMap<Long, HashMap<String, Entry>>()

    /** Bumped on every change — screens read it to redraw. */
    var version by mutableLongStateOf(0L)
        private set

    val ready: Boolean get() = ::app.isInitialized

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        Spaces.init(app)  // whose diary each one is, also when an alarm starts the app
        load()
    }

    /** A shared diary as Cycle shows it: whose, and how much they share ("dates" or "all"). */
    data class Diary(val id: Long, val name: String, val role: String) {
        val datesOnly: Boolean get() = role != "all"
    }

    /** Every diary shared with me: what People / the sync know of, and what's already on this phone. */
    fun diaries(): List<Diary> {
        @Suppress("UNUSED_VARIABLE") val v = version
        val known = Spaces.info.values.filter { it.kind == "cycle" && !it.mine }.associateBy { it.id }
        val ids = (known.keys + synchronized(lock) { all.keys.toList() }).distinct().sorted()
        return ids.map { id ->
            val info = known[id]
            val s = settingsJson(id)
            // Everything: a diary its owner keeps for someone they look after shows that person's name.
            val name = s.optString("name").takeIf { s.optBoolean("for_other") && it.isNotBlank() } ?: info?.ownerName?.ifBlank { null }
                ?: (if (ready) prefs().getString("name_$id", null) else null) ?: "Shared diary"
            Diary(id, name, info?.role ?: if (stocks(id).isNotEmpty()) "all" else "dates")
        }
    }

    fun diary(id: Long): Diary? = diaries().firstOrNull { it.id == id }

    fun hasData(id: Long): Boolean = synchronized(lock) { all[id]?.isNotEmpty() == true }

    // ------------------------------------------------------------------ reading
    private fun settingsJson(id: Long): JSONObject = synchronized(lock) { all[id]?.get("${Cycle.KIND_DAY}/${WellItems.SETTINGS}")?.data } ?: JSONObject()

    /** Their usual cycle and period, as far as the predictions need them. */
    fun hint(id: Long): Int = settingsJson(id).optInt("hint")
    fun periodLen(id: Long): Int = settingsJson(id).optInt("period", CycleMath.DEFAULT_PERIOD)

    fun days(id: Long): Map<Int, CycleDay> {
        @Suppress("UNUSED_VARIABLE") val v = version
        val dates = diary(id)?.datesOnly ?: true
        val rows = synchronized(lock) { all[id]?.entries?.toList().orEmpty() }
        return rows.mapNotNull { (k, e) ->
            if (!k.startsWith("${Cycle.KIND_DAY}/")) return@mapNotNull null
            val day = k.substringAfter('/').toIntOrNull() ?: return@mapNotNull null
            val raw = e.data.optInt("flow").coerceIn(0, 4)
            // "Dates only" says only that a day was a period day (1): count it as one.
            val flow = if (dates) (if (raw > 0) CycleMath.MEDIUM else CycleMath.NONE) else raw
            day to CycleDay(day, flow, if (dates) emptyList() else e.data.optJSONArray("sym").strings(), if (dates) "" else e.data.optString("note"))
        }.toMap()
    }

    fun flowsByEpoch(id: Long): Map<Int, Int> = days(id).values.associate { CycleMath.epoch(it.day) to it.flow }

    fun state(id: Long): CycleMath.State =
        CycleMath.state(flowsByEpoch(id), CycleMath.epoch(FDays.today()), hint(id), periodLen(id))

    fun stocks(id: Long): List<CycleStock> {
        val rows = synchronized(lock) { all[id]?.entries?.toList().orEmpty() }
        return rows.filter { it.key.startsWith("${Cycle.KIND_STOCK}/") }.map { (k, e) ->
            CycleStock(k.substringAfter('/'), e.data.optString("name"), e.data.optInt("count"), e.data.optInt("low"))
        }.sortedBy { it.name.lowercase() }
    }

    // ------------------------------------------------------------------ the heads-up (this phone only)
    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun headsUp(id: Long): Boolean = ready && prefs().getBoolean("heads_$id", false)

    fun headsUpTime(id: Long): Int = if (ready) prefs().getInt("heads_time_$id", 8 * 60) else 8 * 60

    fun setHeadsUp(id: Long, on: Boolean, time: Int = headsUpTime(id)) {
        prefs().edit().putBoolean("heads_$id", on).putInt("heads_time_$id", time).apply()
        version++
        Cycle.schedule(app)
    }

    /** The diaries whose heads-up is on. */
    fun headsUpIds(): List<Long> = if (!ready) emptyList() else diaries().map { it.id }.filter { headsUp(it) }

    /** Discreet, never period words: "Priya: 2 days to go", "Priya: it may be today". Null = nothing to say. */
    fun headsUpText(id: Long): String? {
        val d = diary(id) ?: return null
        val st = state(id)
        if (st.runningNow || st.lateBy > 0) return null
        return when (val n = st.daysUntil) {
            0 -> "${d.name}: it may be today"
            1, 2 -> "${d.name}: $n day${if (n == 1) "" else "s"} to go"
            else -> null
        }
    }

    /** Whether today's heads-up for [id] was already sent (one a day). */
    fun sentToday(id: Long): Boolean = prefs().getInt("sent_$id", 0) == FDays.today()

    fun markSent(id: Long) = prefs().edit().putInt("sent_$id", FDays.today()).apply()

    // ------------------------------------------------------------------ from the sync
    override fun apply(spaceId: Long, changes: List<SyncChange>) {
        if (!::app.isInitialized || changes.isEmpty()) return
        // Remember whose it is, for a heads-up sent before People has loaded.
        Spaces.info[spaceId]?.ownerName?.takeIf { it.isNotBlank() }?.let { prefs().edit().putString("name_$spaceId", it).apply() }
        synchronized(lock) {
            val m = all.getOrPut(spaceId) { HashMap() }
            for (c in changes) {
                val k = "${c.kind}/${c.key}"
                val old = m[k]
                if (old != null && old.updatedMs >= c.updatedMs) continue
                if (c.deleted) m.remove(k)
                else m[k] = Entry(c.data?.let { runCatching { JSONObject(it.toString()) }.getOrNull() } ?: JSONObject(), c.updatedMs)
            }
            version++
        }
        save()
        Cycle.schedule(app)
    }

    override fun drop(spaceId: Long) {
        if (!::app.isInitialized) return
        synchronized(lock) {
            if (all.remove(spaceId) == null) return
            version++
        }
        prefs().edit().remove("heads_$spaceId").remove("heads_time_$spaceId").remove("sent_$spaceId").remove("name_$spaceId").apply()
        save()
        Cycle.schedule(app)
    }

    // ------------------------------------------------------------------ storage
    private fun save() {
        saveJob?.cancel()
        saveJob = io.launch {
            delay(250)
            flush()
        }
    }

    fun flush() {
        if (!ready) return
        val o = JSONObject()
        synchronized(lock) {
            for ((id, m) in all) {
                val arr = JSONArray()
                for ((k, e) in m) arr.put(JSONObject().put("k", k).put("data", e.data).put("updated_ms", e.updatedMs))
                o.put(id.toString(), arr)
            }
        }
        runCatching {
            val f = File(app.filesDir, FILE)
            val tmp = File(app.filesDir, "$FILE.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    private fun load() {
        val o = runCatching { JSONObject(File(app.filesDir, FILE).readText()) }.getOrNull() ?: return
        synchronized(lock) {
            for (id in o.keys()) {
                val sid = id.toLongOrNull() ?: continue
                val arr = o.optJSONArray(id) ?: continue
                val m = HashMap<String, Entry>()
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    m[e.optString("k")] = Entry(e.optJSONObject("data") ?: JSONObject(), e.optLong("updated_ms"))
                }
                all[sid] = m
            }
            version++
        }
    }
}
