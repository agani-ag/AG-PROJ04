package com.agani.syncup.people

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.agani.syncup.MainActivity
import com.agani.syncup.R
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.TokenStore
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Settings → People (user, 3 Dec 2026; docs/mockup/syncup-people.html): connections, groups, requests, sharing,
 * to-dos given to people, Split ledgers. Signed in only. [state] is the server's people/state, kept on the phone
 * too so People opens at once; it's fetched again on open, after every change, and when the server says something
 * changed (SyncUp Live's "people", or a silent push — which also shows a notification for requests and to-dos
 * given to me; the push itself carries no names).
 */
object People {
    private const val PREFS = "people"
    const val CHANNEL = "people"
    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var app: Context? = null
    private var soon: Job? = null

    var state by mutableStateOf<PeopleStateDto?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Bumped when [state] changes (lists that compute from it). */
    var version by mutableIntStateOf(0)
        private set
    /** A SYNC code from a QR, a link or search: People opens on it. */
    var pendingCode by mutableStateOf<String?>(null)

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        Spaces.init(context)
        runCatching {
            val raw = prefs(context).getString("state", null) ?: return@runCatching
            state = gson.fromJson(raw, PeopleStateDto::class.java)
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Signed out: People's copy leaves this phone. */
    fun signedOut(context: Context) {
        state = null
        version++
        prefs(context).edit().remove("state").apply()
        Spaces.clear()
    }

    // ------------------------------------------------------------------ server
    class PeopleException(message: String) : Exception(message)

    private fun auth(context: Context): String =
        TokenStore(context).token()?.let { "Bearer $it" } ?: throw PeopleException("Sign in to use People.")

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: retrofit2.HttpException) {
        val body = runCatching { JSONObject(e.response()?.errorBody()?.string().orEmpty()) }.getOrNull()
        throw PeopleException(body?.optString("error")?.takeIf { it.isNotBlank() } ?: "Something went wrong. Please try again.")
    } catch (e: java.io.IOException) {
        throw PeopleException("No connection. Please try again.")
    }

    suspend fun get(context: Context, url: String, query: Map<String, String> = emptyMap()): JsonObject =
        call { ApiClient.service.getJson(auth(context), url, query) }

    /** POST, then take the fresh state from the answer. An error to show, or null. */
    suspend fun post(context: Context, url: String, body: JsonObject = JsonObject()): Result<JsonObject> = runCatching {
        val r = call { ApiClient.service.postJson(auth(context), url, body) }
        r.getAsJsonObject("state")?.let { take(context, it) }
        r
    }

    suspend fun refresh(context: Context): String? = runCatching {
        loading = true
        val r = get(context, "people/state")
        take(context, r)
        null
    }.getOrElse { it.message ?: "Couldn't load People." }.also {
        loading = false
        error = it
    }

    /** Fetch again in a moment (several changes in a row share one fetch). */
    fun refreshSoon(context: Context, afterMs: Long = 600) {
        val ctx = context.applicationContext
        if (TokenStore(ctx).token() == null) return
        soon?.cancel()
        soon = scope.launch {
            delay(afterMs)
            refresh(ctx)
        }
    }

    private fun take(context: Context, o: JsonObject) {
        val s = gson.fromJson(o, PeopleStateDto::class.java) ?: return
        state = s
        version++
        Spaces.fromState(s.spaces.orEmpty())
        prefs(context).edit().putString("state", o.toString()).apply()
    }

    // ------------------------------------------------------------------ reading the state
    val me: PeopleMeDto? get() = state?.me
    val myId: Long get() = state?.me?.id ?: 0
    val connections: List<ConnectionDto> get() = state?.connections.orEmpty()
    val groups: List<GroupDto> get() = state?.groups.orEmpty()

    /** Requests waiting for me (the Settings row's pill and the Requests tab). */
    val requestCount: Int
        get() = state?.requests?.let { it.connect.orEmpty().size + it.invites.orEmpty().size + it.asks.orEmpty().size } ?: 0

    fun group(id: Long): GroupDto? = groups.firstOrNull { it.id == id }

    fun connectionWith(account: Long): ConnectionDto? = connections.firstOrNull { it.account == account }

    /** The name I know them by: my label, else their name. */
    fun nameOf(account: Long): String {
        if (account == myId) return "You"
        connectionWith(account)?.let { c -> return c.name }
        return state?.names?.get(account.toString()).orEmpty().ifBlank { "Someone" }
    }

    fun labelOf(account: Long): String = connectionWith(account)?.label.orEmpty()

    /** The groups [account] and I are both in. */
    fun groupsWith(account: Long): List<GroupDto> = groups.filter { g -> g.members.orEmpty().any { it.account == account } }

    /** Who I can give a to-do: connections, then each group's other members. */
    data class Assignable(val account: Long, val name: String, val group: GroupDto?, val asksFirst: Boolean? = null)

    fun assignables(): List<Assignable> {
        val out = ArrayList<Assignable>()
        connections.forEach { out += Assignable(it.account, it.name, null) }
        groups.forEach { g -> g.members.orEmpty().filter { it.account != myId }.forEach { out += Assignable(it.account, it.name, g) } }
        return out
    }

    /** People who'd make my to-dos wait for their yes (their "Ask me first", or auto-accept off). */
    val asksFirstMe: Set<Long> get() = state?.asksFirstMe.orEmpty().toSet()

    /** Run [block] after a screen has closed (an editor's Save): errors show as a toast. */
    fun background(context: Context, block: suspend () -> String?) {
        val ctx = context.applicationContext
        scope.launch {
            val err = runCatching { block() }.getOrElse { it.message }
            if (err != null) withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, err, android.widget.Toast.LENGTH_LONG).show() }
        }
    }

    fun spaceFor(kind: String, list: String): SpaceDto? = state?.spaces.orEmpty().firstOrNull { it.mine && it.kind == kind && it.list == list }

    /** Lists shared into group [gid] (mine and others'). */
    fun spacesIn(gid: Long): List<SpaceDto> = state?.spaces.orEmpty().filter { gid in it.groups.orEmpty() }

    /** The to-do I gave, by its assignment. */
    fun given(id: Long): AssignmentDto? = state?.assignments?.given.orEmpty().firstOrNull { it.id == id }

    val waiting: List<AssignmentDto> get() = state?.assignments?.waiting.orEmpty()

    fun ledgerNet(group: Long? = null, connection: Long? = null): LedgerSumDto? =
        state?.ledgers.orEmpty().firstOrNull { (group != null && it.group == group) || (connection != null && it.connection == connection) }

    // ------------------------------------------------------------------ actions (each returns an error to show, or null)
    private fun body(vararg kv: Pair<String, Any?>): JsonObject = JsonObject().apply {
        for ((k, v) in kv) when (v) {
            null -> Unit
            is String -> addProperty(k, v)
            is Number -> addProperty(k, v)
            is Boolean -> addProperty(k, v)
            is JsonObject -> add(k, v)
            is JsonArray -> add(k, v)
            is List<*> -> add(k, JsonArray().apply { v.forEach { x -> if (x is Number) add(x) else if (x is JsonObject) add(x) else add(x.toString()) } })
            else -> addProperty(k, v.toString())
        }
    }

    private suspend fun act(context: Context, url: String, vararg kv: Pair<String, Any?>): String? =
        post(context, url, body(*kv)).exceptionOrNull()?.message

    suspend fun lookup(context: Context, code: String): Result<CodeDto> = runCatching {
        gson.fromJson(get(context, "people/code/" + com.agani.syncup.qr.Qr.codeOf(code)), CodeDto::class.java)
    }

    suspend fun connect(context: Context, code: String) = act(context, "people/connect", "code" to com.agani.syncup.qr.Qr.codeOf(code))
    suspend fun connectMember(context: Context, account: Long) = act(context, "people/connect", "account" to account)
    suspend fun answerConnect(context: Context, id: Long, accept: Boolean) = act(context, "people/connections/$id/answer", "accept" to accept)
    suspend fun label(context: Context, id: Long, label: String) = act(context, "people/connections/$id/label", "label" to label)
    suspend fun removeConnection(context: Context, id: Long) = act(context, "people/connections/$id/remove")
    suspend fun newGroup(context: Context, name: String, icon: String, colour: String): Result<Long> =
        post(context, "people/groups/new", body("name" to name, "icon" to icon, "colour" to colour)).map { it.get("group")?.asLong ?: 0L }
    suspend fun editGroup(context: Context, id: Long, name: String?, icon: String?, colour: String?) =
        act(context, "people/groups/$id/edit", "name" to name, "icon" to icon, "colour" to colour)
    suspend fun deleteGroup(context: Context, id: Long) = act(context, "people/groups/$id/delete")
    suspend fun leaveGroup(context: Context, id: Long) = act(context, "people/groups/$id/leave")
    suspend fun invite(context: Context, id: Long, accounts: List<Long>) = act(context, "people/groups/$id/invite", "accounts" to accounts)
    suspend fun uninvite(context: Context, id: Long, account: Long) = act(context, "people/groups/$id/uninvite", "account" to account)
    suspend fun join(context: Context, code: String): Result<Long> =
        post(context, "people/groups/join", body("code" to com.agani.syncup.qr.Qr.codeOf(code))).map { it.get("group")?.asLong ?: 0L }
    suspend fun answerInvite(context: Context, id: Long, accept: Boolean) = act(context, "people/invites/$id/answer", "accept" to accept)
    suspend fun removeMember(context: Context, group: Long, account: Long) = act(context, "people/groups/$group/remove", "account" to account)
    suspend fun makeOwner(context: Context, group: Long, account: Long) = act(context, "people/groups/$group/owner", "account" to account)
    suspend fun ask(context: Context, account: Long) = act(context, "people/ask", "account" to account)
    suspend fun answerAsk(context: Context, id: Long) = act(context, "people/asks/$id/answer")
    suspend fun leaveSpace(context: Context, id: Long) = act(context, "people/spaces/$id/leave")
    suspend fun settings(context: Context, autoAccept: Boolean? = null, askFirst: List<Long>? = null) =
        act(context, "people/settings", "auto_accept" to autoAccept, "ask_first" to askFirst)

    /** Share list [list] of [kind] ("tasklist", "shoplist", "cycle") — [shares] is the whole set; empty stops sharing. */
    suspend fun share(context: Context, kind: String, list: String, name: String, data: JSONObject?, shares: List<ShareDto>): String? {
        val arr = JsonArray()
        shares.forEach { s ->
            arr.add(JsonObject().apply {
                s.group?.let { addProperty("group", it) }
                s.account?.let { addProperty("account", it) }
                s.via?.let { addProperty("via", it) }
                addProperty("role", s.role)
            })
        }
        val b = body("kind" to kind, "list" to list, "name" to name, "shares" to arr)
        data?.let { b.add("data", com.google.gson.JsonParser.parseString(it.toString())) }
        val err = post(context, "people/share", b).exceptionOrNull()?.message
        if (err == null) {
            // The list moved (or moved back) on the server: this phone fetches it now.
            when (kind) {
                "tasklist" -> com.agani.syncup.calendar.CalendarSync.syncNow()
                "shoplist" -> com.agani.syncup.shopping.ShoppingSync.syncNow()
                "cycle" -> com.agani.syncup.sync.ItemSync.forType(com.agani.syncup.sync.SyncType.CYCLE)?.syncNow()
            }
        }
        return err
    }

    suspend fun assign(context: Context, to: Long, group: Long?, giverKey: String, task: JSONObject): Result<Long> =
        post(context, "people/assign", body("to" to to, "group" to group, "giver_key" to giverKey,
            "task" to com.google.gson.JsonParser.parseString(task.toString()).asJsonObject)).map { it.get("assignment")?.asLong ?: 0L }

    suspend fun editAssignment(context: Context, id: Long, task: JSONObject) =
        act(context, "people/assignments/$id/edit", "task" to com.google.gson.JsonParser.parseString(task.toString()).asJsonObject)
    suspend fun cancelAssignment(context: Context, id: Long) = act(context, "people/assignments/$id/cancel")
    suspend fun answerAssignment(context: Context, id: Long, accept: Boolean): String? =
        act(context, "people/assignments/$id/answer", "accept" to accept).also {
            if (it == null && accept) com.agani.syncup.calendar.CalendarSync.syncNow()
        }

    suspend fun ledger(context: Context, group: Long? = null, connection: Long? = null): Result<LedgerDto> = runCatching {
        val q = if (group != null) mapOf("group" to group.toString()) else mapOf("connection" to connection.toString())
        gson.fromJson(get(context, "people/ledger", q), LedgerDto::class.java)
    }

    suspend fun ledgerAdd(context: Context, body: JsonObject): Result<LedgerDto> =
        post(context, "people/ledger/add", body).map { gson.fromJson(it.getAsJsonObject("ledger"), LedgerDto::class.java) }
            .also { if (it.isSuccess) refreshSoon(context) }

    suspend fun ledgerDelete(context: Context, id: Long): Result<LedgerDto> =
        post(context, "people/ledger/$id/delete").map { gson.fromJson(it.getAsJsonObject("ledger"), LedgerDto::class.java) }
            .also { if (it.isSuccess) refreshSoon(context) }

    suspend fun beforeDelete(context: Context): Result<BeforeDeleteDto> = runCatching {
        gson.fromJson(get(context, "people/before-delete"), BeforeDeleteDto::class.java)
    }

    // ------------------------------------------------------------------ pushes and live
    /** SyncUp Live said People changed for me: fetch (no notification — the push shows those). */
    fun onLive(context: Context) = refreshSoon(context, 300)

    /**
     * A silent "people" push: fetch, then say what came — a connection request, a group invitation, Ask to see, or a
     * to-do given to me (with Done). Changes that need no notice just refresh.
     */
    suspend fun onPush(context: Context, what: String, id: Long?) {
        init(context)
        refresh(context)
        if (what == "assigned") com.agani.syncup.calendar.CalendarSync.syncBlocking()
        val s = state ?: return
        val r = s.requests
        when (what) {
            "connect" -> r?.connect.orEmpty().firstOrNull { it.id == id }?.let {
                notify(context, "connect:${it.id}", "${it.name} wants to connect", "Accept or decline in People.", "requests")
            }
            "invite" -> r?.invites.orEmpty().firstOrNull { it.id == id }?.let {
                notify(context, "invite:${it.id}", "${it.by.ifBlank { "Someone" }} invites you to ${it.group?.name.orEmpty()}",
                    "${it.group?.members ?: 0} members. Join or decline in People.", "requests")
            }
            "ask" -> r?.asks.orEmpty().firstOrNull { it.id == id }?.let {
                notify(context, "ask:${it.id}", "${it.name} asks to see your calendar", "You choose which lists, and how much.", "requests")
            }
            "assigned" -> {
                val key = "as-$id"
                val t = com.agani.syncup.calendar.CalendarStore.task(key)
                val from = t?.fromName ?: "Someone"
                notify(context, "assigned:$id", "$from gave you a to-do",
                    listOfNotNull(t?.title, t?.whenText()?.takeIf { it.isNotBlank() }).joinToString(" · ") + "\nIt's in your To-do.",
                    "calendar:$key", doneTask = key)
            }
            "waiting" -> s.assignments?.waiting.orEmpty().firstOrNull { it.id == id }?.let {
                notify(context, "waiting:${it.id}", "${it.byName} gave you a to-do", "${it.title} — accept or decline it in To-do.", "calendar:")
            }
        }
    }

    private fun notify(context: Context, tag: String, title: String, text: String, open: String, doneTask: String? = null) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(NotificationChannel(CHANNEL, "People: requests and to-dos", NotificationManager.IMPORTANCE_HIGH))
        }
        val id = tag.hashCode()
        val intent = if (open.startsWith("calendar:")) {
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TOOL, "CALENDAR")
                .putExtra(MainActivity.EXTRA_TOOL_ARG, open.removePrefix("calendar:"))
        } else {
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TOOL, "PEOPLE").putExtra(MainActivity.EXTRA_TOOL_ARG, open)
        }
        val pi = PendingIntent.getActivity(
            context, id, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pi)
        if (doneTask != null) {
            val done = PendingIntent.getBroadcast(
                context, id + 1,
                Intent(context, PeopleDoneReceiver::class.java).putExtra("task", doneTask).putExtra("notif", id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, "Done", done)
            b.addAction(0, "Open", pi)
        }
        runCatching { mgr.notify(id, b.build()) }
    }
}

/** "Done" on a to-do someone gave me, from its notification: ticked here, then synced (the giver sees Done). */
class PeopleDoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("task") ?: return
        val notif = intent.getIntExtra("notif", 0)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                com.agani.syncup.calendar.CalendarStore.init(context)
                if (com.agani.syncup.calendar.CalendarStore.task(key) == null) com.agani.syncup.calendar.CalendarSync.syncBlocking()
                withContext(Dispatchers.Main) { com.agani.syncup.calendar.CalendarStore.complete(key) }
                com.agani.syncup.calendar.CalendarStore.flush()
                com.agani.syncup.calendar.CalendarSync.syncBlocking()
                context.getSystemService(NotificationManager::class.java)?.cancel(notif)
            } finally {
                pending.finish()
            }
        }
    }
}
