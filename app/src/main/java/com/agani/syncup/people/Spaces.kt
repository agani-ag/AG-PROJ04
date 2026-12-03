package com.agani.syncup.people

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.agani.syncup.data.SpaceSyncDto
import com.agani.syncup.data.SyncChange
import com.google.gson.JsonObject
import org.json.JSONObject

/**
 * People's shared lists on this phone ("spaces", user 3 Dec 2026). A list I share stays mine (same ids); a list
 * someone else shares with me is kept under "s<space id>:<their id>" — its to-dos' "list" too — so it never clashes
 * with mine (everyone has a "personal" list). The sync turns those back into the server's keys ([toServer]).
 *
 * [info]: every shared list I see or share, with my role — from the sync answers and from people/state.
 * [byName]: who changed an item last, when it wasn't me ("Added by Amma", "Bought by Karthik").
 */
object Spaces {
    data class Info(
        val id: Long,
        val kind: String,
        val list: String,
        val name: String,
        val owner: Long,
        val ownerName: String,
        val mine: Boolean,
        val role: String,
        val groups: List<Long> = emptyList(),
    ) {
        /** Can change its items (the owner and Editors). */
        val canEdit: Boolean get() = mine || role == "owner" || role == "edit"
        val roleText: String get() = roleLabel(role)
    }

    val info = mutableStateMapOf<Long, Info>()
    val byName = mutableStateMapOf<String, String>()
    private var app: Context? = null
    private val prefixRe = Regex("^s(\\d+):")

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val p = prefs() ?: return
        runCatching {
            val o = JSONObject(p.getString("info", "{}").orEmpty())
            for (k in o.keys()) {
                val i = o.getJSONObject(k)
                info[k.toLong()] = Info(
                    i.optLong("id"), i.optString("kind"), i.optString("list"), i.optString("name"), i.optLong("owner"),
                    i.optString("owner_name"), i.optBoolean("mine"), i.optString("role"),
                    i.optJSONArray("groups")?.let { a -> (0 until a.length()).map { a.optLong(it) } }.orEmpty(),
                )
            }
            val b = JSONObject(p.getString("by", "{}").orEmpty())
            for (k in b.keys()) byName[k] = b.optString(k)
        }
    }

    private fun prefs() = app?.getSharedPreferences("people_spaces", Context.MODE_PRIVATE)

    private fun save() {
        val o = JSONObject()
        for ((k, i) in info) o.put(k.toString(), JSONObject().put("id", i.id).put("kind", i.kind).put("list", i.list).put("name", i.name)
            .put("owner", i.owner).put("owner_name", i.ownerName).put("mine", i.mine).put("role", i.role)
            .put("groups", org.json.JSONArray(i.groups)))
        val b = JSONObject()
        byName.entries.toList().takeLast(4000).forEach { (k, v) -> b.put(k, v) }
        prefs()?.edit()?.putString("info", o.toString())?.putString("by", b.toString())?.apply()
    }

    // ------------------------------------------------------------------ ids
    fun prefix(id: Long) = "s$id:"

    /** The space a local id belongs to (someone else's list), or null for my own. */
    fun spaceOf(localId: String): Long? = prefixRe.find(localId)?.groupValues?.get(1)?.toLongOrNull()

    /** The server's id for a local one. */
    fun strip(localId: String): String = if (spaceOf(localId) != null) localId.substringAfter(':') else localId

    /** A change from someone else's list → this phone's ids. */
    fun toLocal(spaceId: Long, c: SyncChange): SyncChange {
        val p = prefix(spaceId)
        val data = c.data?.deepCopy()?.also { d ->
            if (d.has("list") && d.get("list").isJsonPrimitive) d.addProperty("list", p + d.get("list").asString)
        }
        return c.copy(key = p + c.key, data = data)
    }

    /** A change going up: someone else's list goes back to its server ids, with its space. */
    fun toServer(c: SyncChange): SyncChange {
        val sp = spaceOf(c.key) ?: return c
        val data: JsonObject? = c.data?.deepCopy()?.also { d ->
            if (d.has("list") && d.get("list").isJsonPrimitive) d.addProperty("list", strip(d.get("list").asString))
        }
        return c.copy(key = strip(c.key), data = data, space = sp)
    }

    // ------------------------------------------------------------------ what I see
    /** The shared list behind a local list id: someone else's ("s12:personal"), or one of mine that I share. */
    fun forList(kind: String, localListId: String): Info? {
        spaceOf(localListId)?.let { return info[it] }
        return info.values.firstOrNull { it.mine && it.kind == kind && it.list == localListId }
    }

    /** My role for an item: "owner" for my own things, else the shared list's role ("view" if not known yet). */
    fun roleOf(localId: String): String {
        val sp = spaceOf(localId) ?: return "owner"
        return info[sp]?.role ?: "view"
    }

    fun canEdit(localId: String): Boolean = roleOf(localId).let { it == "owner" || it == "edit" }

    internal fun rememberBy(spaceId: Long, mine: Boolean, changes: List<SyncChange>, me: Long?) {
        var changed = false
        for (c in changes) {
            val local = if (mine) c.key else prefix(spaceId) + c.key
            val by = c.by.orEmpty()
            if (c.deleted) {
                if (byName.remove(local) != null) changed = true
            } else if (by.isNotBlank() && c.byId != null && c.byId != me) {
                if (byName[local] != by) { byName[local] = by; changed = true }
            } else if (byName.remove(local) != null) changed = true
        }
        if (changed) save()
    }

    /** The sync's list of [kind] spaces (it has them all for that kind). */
    internal fun fromSync(kind: String, spaces: List<SpaceSyncDto>) {
        info.keys.filter { info[it]?.kind == kind && spaces.none { s -> s.id == it } }.forEach { info.remove(it) }
        for (s in spaces) info[s.id] = Info(s.id, s.kind, s.list, s.name, s.owner, s.ownerName, s.mine, s.role, s.groups.orEmpty())
        save()
    }

    /** people/state has every space I see or share. */
    internal fun fromState(spaces: List<SpaceDto>) {
        info.keys.filter { k -> spaces.none { it.id == k } }.forEach { info.remove(it) }
        for (s in spaces) info[s.id] = Info(s.id, s.kind, s.list, s.name, s.owner, s.ownerName, s.mine, s.role, s.groups.orEmpty())
        save()
    }

    fun clear() {
        info.clear()
        byName.clear()
        save()
    }

    fun roleLabel(role: String): String = when (role) {
        "edit" -> "Editor"
        "view" -> "Viewer"
        "busy" -> "Busy only"
        "dates" -> "Dates only"
        "all" -> "Everything"
        "owner" -> "Owner"
        else -> "Not shared"
    }
}
