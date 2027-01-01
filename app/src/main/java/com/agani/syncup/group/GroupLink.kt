package com.agani.syncup.group

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.BuildConfig
import com.agani.syncup.decide.Together
import com.agani.syncup.party.Party
import com.agani.syncup.party.PartyClock
import com.agani.syncup.quickshare.QsPhase
import com.agani.syncup.quickshare.QuickShare
import com.agani.syncup.walkie.Walkie
import com.agani.syncup.watchparty.WatchParty
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.BandwidthInfo
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** What a group is doing right now — the host switches it, every phone follows. */
enum class GroupMode(val key: String, val label: String) {
    MUSIC("music", "Music party"),
    WATCH("watch", "Watch together"),
    WALKIE("walkie", "Walkie talkie"),
    SHARE("share", "Share files"),
    PHOTOS("photos", "Group photos");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

enum class GroupRole { NONE, HOST, GUEST }

enum class GroupPhase {
    IDLE,
    /** Host: the group is on (phones nearby can find it). */
    HOSTING,
    /** Guest: asked to join, waiting for the host to accept. */
    JOINING,
    /** Guest: in the group. */
    IN_GROUP,
    /** Guest: the host's phone dropped — finding it again (what's playing carries on). */
    RECONNECTING,
}

/** A group a nearby phone is hosting (from its advertisement). */
class GroupRoom(
    val endpointId: String, val groupId: String, val name: String, val host: String, val people: Int, val mode: GroupMode, val title: String,
)

/** Host: someone asked to join (both phones show [code]). */
class GroupJoinRequest(val endpointId: String, val token: String, val name: String, val code: String)

/**
 * Someone in the group, host first. [quality] = their link's [BandwidthInfo.Quality] (LOW = Bluetooth only).
 * [far]: reached over the internet (not nearby, and not on the host's Wi-Fi). [mobile]: their phone is on mobile data.
 */
class GroupPerson(
    val name: String, val token: String, val host: Boolean, val quality: Int, val far: Boolean = false, val mobile: Boolean = false,
)

/** How a phone is connected to its group now (the tag on the group bar and beside each person; user, 1 Jan 2027). */
enum class GroupWay(val label: String) {
    /** Straight between the phones, over Wi-Fi. */
    WIFI("Wi-Fi"),
    BLUETOOTH("Bluetooth · slow"),
    /** Over the internet, on Wi-Fi. */
    INTERNET("Internet"),
    /** Over the internet, on mobile data. */
    MOBILE("Mobile data"),
    CONNECTING("Connecting…");

    companion object {
        fun of(quality: Int, far: Boolean, mobile: Boolean): GroupWay = when {
            far -> if (mobile) MOBILE else INTERNET
            quality == BandwidthInfo.Quality.LOW -> BLUETOOTH
            quality == BandwidthInfo.Quality.MEDIUM || quality == BandwidthInfo.Quality.HIGH -> WIFI
            else -> CONNECTING
        }
    }
}

/**
 * One mode's side of the group link (Music party, Watch together, Walkie talkie, Share files, Group photos).
 * On the host, an endpoint id is a guest; on a guest, it is the host. Main thread, except
 * [onReceive] / [onTransfer] / [onFile], which come from Nearby or [NetLink] (also the main thread).
 */
internal interface GroupChannel {
    /** A message on this mode's channel (the channel byte already taken off). */
    fun onReceive(endpointId: String, body: ByteArray, arrivedNs: Long)
    fun onTransfer(endpointId: String, update: PayloadTransferUpdate) {}
    fun onFile(endpointId: String, file: GroupInFile) {}
    /** Host: a phone came in (or came back after a drop). */
    fun onMemberIn(endpointId: String, token: String, name: String) {}
    /** Host: a phone went. */
    fun onMemberOut(endpointId: String) {}
    /** Guest: (re)connected to the host. */
    fun onLinkUp() {}
    /** Guest: the host's phone dropped (finding it again). */
    fun onLinkDown() {}
    /** Guest: a new clock measurement (see [GroupLink.clock]). */
    fun onClock() {}
    /** The group is in this mode now. [resume]: it was in it before — carry on from there. */
    fun activate(resume: Boolean)
    /** The group switched to another mode: stop, but keep what's needed to come back. */
    fun deactivate()
    /** The group is over (left / ended): forget everything. */
    fun reset()
    /** One line for the notification. */
    fun statusText(): String? = null
}

/**
 * SyncUp Group: the one connection a group of nearby phones shares, whatever they do together.
 *
 * Google Nearby Connections, star-shaped: the host's phone in the middle, up to [MAX_PHONES] in all.
 * This object owns finding groups, joining (code + Accept), who's in, each phone's link speed, the
 * host's clock (measured once — music and video both use it), reconnecting, and the notification
 * ([GroupService]). The modes — [Party] (music), [WatchParty], [GroupWalkie], [GroupShare], [GroupPhotos] — run on
 * top of it: each has its own channel (the first byte of every message), and the host's
 * [switchTo] moves every phone to another mode at once — nobody joins again.
 *
 * Phones that aren't nearby (user, 1 Jan 2027) come in over the internet with a code, or straight over the same
 * Wi-Fi: [NetLink]. Their endpoint ids start with "net:"; to the modes they're phones like any other, and one group
 * can have both.
 *
 * Main thread for everything public (Nearby calls back there too).
 */
object GroupLink {
    private const val TAG = "Group"
    private const val SERVICE_ID = "com.agani.syncup.group"
    private const val PREFS = "group"
    /** Phones in a group, the host included (Watch together's limit, for every mode). */
    const val MAX_PHONES = 8
    private const val SEP = '\u001F'

    internal const val CH_GROUP: Byte = 0
    internal const val CH_MUSIC: Byte = 1
    internal const val CH_WATCH: Byte = 2
    internal const val CH_WALKIE: Byte = 3
    internal const val CH_SHARE: Byte = 4
    /** Decide's Coin toss / Wheel for everyone ([Together]): a side channel, not a mode — it works whatever mode is on. */
    internal const val CH_DECIDE: Byte = 5
    internal const val CH_PHOTOS: Byte = 6

    private val strategy = Strategy.P2P_STAR
    private lateinit var app: Context
    private val client: ConnectionsClient by lazy { Nearby.getConnectionsClient(app) }
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private var ready = false

    // ------------------------------------------------------------------ what the screens show
    var role by mutableStateOf(GroupRole.NONE)
        private set
    var phase by mutableStateOf(GroupPhase.IDLE)
        private set
    /** Groups nearby (while looking). */
    val rooms = mutableStateListOf<GroupRoom>()
    var groupName by mutableStateOf("")
        private set
    var hostName by mutableStateOf("")
        private set
    /** Everyone in the group, host first. */
    val people = mutableStateListOf<GroupPerson>()
    var mode by mutableStateOf(GroupMode.MUSIC)
        private set
    /** Goes up with every switch (screens follow it to the new mode). */
    var modeGen by mutableIntStateOf(0)
        private set
    /** Guest, joining: the code both phones show. */
    var joinCode by mutableStateOf("")
        private set
    val joinRequests = mutableStateListOf<GroupJoinRequest>()
    /** Something to tell the user once (a toast). */
    var notice by mutableStateOf<String?>(null)
    /** Guest: the group ended (shown until dismissed). */
    var ended by mutableStateOf<String?>(null)
        private set
    /** Guest: the host just switched the group (from → to), shown for a moment. */
    var switched by mutableStateOf<Pair<GroupMode, GroupMode>?>(null)
        private set
    /** Guest: this phone's link to the host ([BandwidthInfo.Quality]). */
    var linkQuality by mutableIntStateOf(BandwidthInfo.Quality.UNKNOWN)
        private set
    /** Someone asked to see the group's mode screen (a card, the notification): screens go there. */
    var openRequest by mutableIntStateOf(0)
        private set
    /** Guest: this phone reaches the host over the internet (not nearby, not the same Wi-Fi). */
    var farFromHost by mutableStateOf(false)
        private set
    /** Joining with a code, before the group has answered. */
    var joiningFar by mutableStateOf(false)
        private set
    /** Host: the notification's Switch was tapped — the app shows the Switch sheet (it sets this back). */
    var switchWanted by mutableStateOf(false)
    /** Host: just started a group for people anywhere — the app shows its code and QR (it sets this back). */
    var inviteWanted by mutableStateOf(false)

    val active: Boolean get() = phase != GroupPhase.IDLE
    /** In a group (not just asking to join). */
    val inGroup: Boolean get() = phase == GroupPhase.HOSTING || phase == GroupPhase.IN_GROUP || phase == GroupPhase.RECONNECTING
    val isHost: Boolean get() = role == GroupRole.HOST
    val peopleNames: List<String> get() = people.map { it.name }
    /** Phones on a slow (Bluetooth-only) link. */
    val slowPeople: List<String> get() = people.filter { it.quality == BandwidthInfo.Quality.LOW }.map { it.name }
    /** People who are in over the internet. */
    val farPeople: List<String> get() = people.filter { it.far }.map { it.name }
    /** Someone in the group is far away: voices keep a little more in hand, as the internet is less even. */
    val anyFar: Boolean get() = farFromHost || people.any { it.far }

    /** How this phone is connected to the group now; null while the host is alone with no one invited. */
    val myWay: GroupWay?
        get() = when {
            phase == GroupPhase.RECONNECTING -> GroupWay.CONNECTING
            !isHost -> GroupWay.of(linkQuality, farFromHost, NetLink.mobile)
            people.any { it.far } || (people.size == 1 && NetLink.state != FarState.OFF) -> GroupWay.of(0, true, NetLink.mobile)
            people.size == 1 -> null
            slowPeople.isNotEmpty() -> GroupWay.BLUETOOTH
            else -> GroupWay.WIFI
        }

    /** The host's clock, as this phone sees it (guests); measured once for every mode. */
    internal val clock = PartyClock()
    internal val myName: String get() = QuickShare.myName.ifBlank { "SyncUp" }
    internal var myToken = ""
        private set

    // ------------------------------------------------------------------ inside
    private class Member(val endpointId: String, val token: String, val name: String) {
        @Volatile var quality = BandwidthInfo.Quality.UNKNOWN
        /** Over the internet (false: nearby, or straight over the same Wi-Fi). */
        @Volatile var far = false
        /** Their phone is on mobile data. */
        @Volatile var mobile = false
    }

    /** Hosting: phones nearby can find the group (else it's only for those with its code). */
    private var nearby = true

    private var groupId = ""
    private var title = ""
    @Volatile internal var hostEndpoint: String? = null
        private set
    /** Host: the guests, by endpoint id. */
    private val members = ConcurrentHashMap<String, Member>()
    private val pendingJoins = HashMap<String, GroupJoinRequest>()
    /** Phones let in once: back after a drop, they come straight in. */
    private val knownTokens = HashMap<String, String>()
    private val channels = HashMap<GroupMode, GroupChannel>()
    /** The modes this group has been in (switching back carries on). */
    private val modesUsed = HashSet<GroupMode>()
    private var opts = JSONObject()
    private var heartbeat: Job? = null
    private var readvertise: Runnable? = null
    private var pinger: Job? = null
    private var pingId = 0
    private val pingSent = HashMap<Int, Long>()
    private var leaving = false
    private var stateSeq = 0
    private var lastSeq = -1
    /** Guest: the group's mode is running on this phone (after the first "group" message). */
    private var modeOn = false

    fun init(context: Context) {
        if (ready) return
        ready = true
        app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        myToken = prefs.getString("token", null) ?: UUID.randomUUID().toString().take(12).also { prefs.edit().putString("token", it).apply() }
        QuickShare.init(app)
        NetLink.init(app, farSide)
        // The modes sign in to their channels.
        Party.init(app)
        WatchParty.init(app)
        GroupWalkie.init(app)
        GroupShare.init(app)
        GroupPhotos.init(app)
    }

    internal fun register(mode: GroupMode, channel: GroupChannel) {
        channels[mode] = channel
    }

    /** The mode's options the host chose when switching (e.g. Walkie talkie's talk style). */
    internal fun option(key: String): String = opts.optString(key)

    private fun channelByte(m: GroupMode): Byte = when (m) {
        GroupMode.MUSIC -> CH_MUSIC
        GroupMode.WATCH -> CH_WATCH
        GroupMode.WALKIE -> CH_WALKIE
        GroupMode.SHARE -> CH_SHARE
        GroupMode.PHOTOS -> CH_PHOTOS
    }

    private fun modeOf(ch: Byte): GroupMode? = when (ch) {
        CH_MUSIC -> GroupMode.MUSIC
        CH_WATCH -> GroupMode.WATCH
        CH_WALKIE -> GroupMode.WALKIE
        CH_SHARE -> GroupMode.SHARE
        CH_PHOTOS -> GroupMode.PHOTOS
        else -> null
    }

    /** Another nearby feature is busy on this phone (only one can use Nearby at a time). */
    fun busyElsewhere(): String? = when {
        QuickShare.phase != QsPhase.IDLE -> "Finish SyncUp Share first"
        Walkie.active -> "Leave Walkie Talkie first"
        else -> null
    }

    /** Ask to see the group's current mode (the screens route there). */
    fun requestOpen() {
        openRequest++
    }

    /** Host: open "Switch the group to…" (the notification's Switch). */
    fun requestSwitch() {
        if (isHost && inGroup) switchWanted = true
    }

    /** This group's id (settings kept per group, e.g. volume-key talk). */
    internal val id: String get() = groupId

    // ================================================================== browsing (guests)
    fun startBrowsing() {
        if (active && phase != GroupPhase.RECONNECTING) return
        if (busyElsewhere() != null) return
        if (phase == GroupPhase.IDLE) rooms.clear()
        client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { e -> if (!isAlready(e)) notice = friendly(e) }
    }

    fun stopBrowsing() {
        if (phase == GroupPhase.IDLE || phase == GroupPhase.HOSTING) runCatching { client.stopDiscovery() }
        if (phase == GroupPhase.IDLE) rooms.clear()
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE_ID) return
            val p = info.endpointName.split(SEP)
            if (p.getOrNull(0) != "G1" || p.size < 7) return
            val room = GroupRoom(endpointId, p[1], p[2], p[3], p[4].toIntOrNull() ?: 1, GroupMode.of(p[5]) ?: GroupMode.MUSIC, p[6])
            rooms.removeAll { it.endpointId == endpointId || it.groupId == room.groupId }
            rooms.add(room)
            // Back after a drop: rejoin our group by itself.
            if (phase == GroupPhase.RECONNECTING && room.groupId == groupId) rejoin(room)
        }

        override fun onEndpointLost(endpointId: String) {
            rooms.removeAll { it.endpointId == endpointId }
        }
    }

    // ================================================================== hosting
    /**
     * Start a group in [startMode]; that mode starts on this phone at once. [nearbyToo]: phones around can find it
     * (needs the Nearby permission and Bluetooth). [far]: people can come over the internet with its code.
     */
    fun startGroup(name: String, startMode: GroupMode, nearbyToo: Boolean = true, far: Boolean = false, options: JSONObject = JSONObject()): Boolean {
        if (active) return false
        busyElsewhere()?.let {
            notice = it
            return false
        }
        runCatching { client.stopDiscovery() }
        clear()
        role = GroupRole.HOST
        phase = GroupPhase.HOSTING
        groupId = UUID.randomUUID().toString().take(6)
        groupName = name.trim().ifBlank { "$myName's group" }.take(30)
        hostName = myName
        mode = startMode
        modeGen = 1
        opts = options
        nearby = nearbyToo
        refreshPeople()
        advertise()
        if (far || !nearbyToo) inviteFar()
        heartbeat = io.launch {
            while (isActive) {
                delay(10_000)
                main.post { if (role == GroupRole.HOST) broadcastGroup() }
            }
        }
        GroupService.start(app)
        modesUsed.add(startMode)
        channels[startMode]?.activate(resume = false)
        return true
    }

    /**
     * Host: move the whole group to [to]. [resume]: carry on where that mode was (else it starts
     * fresh — the caller then gives it its video / songs). [options]: e.g. {"talk": "hold"}.
     */
    fun switchTo(to: GroupMode, options: JSONObject = JSONObject(), resume: Boolean = true) {
        if (role != GroupRole.HOST) return
        if (to == mode) {
            opts = options
            return
        }
        val from = mode
        channels[from]?.deactivate()
        mode = to
        modeGen++
        opts = options
        // Everyone switches first, so they're ready for the new mode's first word.
        broadcastGroup()
        val carryOn = resume && to in modesUsed
        modesUsed.add(to)
        channels[to]?.activate(carryOn)
        title = ""
        readvertiseSoon()
        GroupService.refresh(app)
    }

    /** Host: what's on now ("Evening Walk", "Leo (2023)") — phones nearby see it with the group. */
    internal fun setTitle(t: String) {
        if (role != GroupRole.HOST || t == title) return
        title = t
        readvertiseSoon()
        GroupService.refresh(app)
    }

    private fun advertisedName(): String = listOf(
        "G1", groupId, groupName.take(30), hostName.take(24), people.size.toString(), mode.key, title.take(28),
    ).joinToString(SEP.toString())

    /** Host: people far away can join too, with the group's code ([NetLink.code]). On until the group ends. */
    fun inviteFar() {
        if (role != GroupRole.HOST || NetLink.state != FarState.OFF) return
        NetLink.open(myToken, myName, group = { groupName }, full = { members.size >= MAX_PHONES - 1 })
    }

    private fun advertise() {
        if (!nearby) return
        client.startAdvertising(advertisedName(), SERVICE_ID, hostLifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { e -> if (!isAlready(e)) notice = friendly(e) }
    }

    /** People / mode / what's on changed: phones nearby see it a moment later (debounced). */
    private fun readvertiseSoon() {
        if (role != GroupRole.HOST || !nearby) return
        readvertise?.let { main.removeCallbacks(it) }
        readvertise = Runnable {
            if (role != GroupRole.HOST) return@Runnable
            runCatching { client.stopAdvertising() }
            advertise()
        }.also { main.postDelayed(it, 2_500) }
    }

    fun acceptJoin(r: GroupJoinRequest) {
        joinRequests.remove(r)
        if (NetLink.isFar(r.endpointId)) return NetLink.accept(r.endpointId)
        knownTokens[r.token] = r.name
        client.acceptConnection(r.endpointId, payloads).addOnFailureListener { e -> notice = friendly(e) }
    }

    fun declineJoin(r: GroupJoinRequest) {
        joinRequests.remove(r)
        if (NetLink.isFar(r.endpointId)) return NetLink.reject(r.endpointId)
        pendingJoins.remove(r.endpointId)
        runCatching { client.rejectConnection(r.endpointId) }
    }

    /** Host: take someone out of the group. */
    fun remove(name: String) {
        if (role != GroupRole.HOST) return
        val m = members.values.firstOrNull { it.name == name } ?: return
        knownTokens.remove(m.token)
        send(m.endpointId, groupPayload(msg("removed")))
        if (NetLink.isFar(m.endpointId)) NetLink.reject(m.endpointId, m.token)
        else main.postDelayed({ runCatching { client.disconnectFromEndpoint(m.endpointId) } }, 300)
        dropMember(m.endpointId)
    }

    private val hostLifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (role != GroupRole.HOST) return run { client.rejectConnection(endpointId) }
            val parts = info.endpointName.split(SEP)
            val token = parts.getOrNull(0).orEmpty()
            val name = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "A guest"
            val r = GroupJoinRequest(endpointId, token, name, info.authenticationDigits)
            pendingJoins[endpointId] = r
            val back = token.isNotBlank() && knownTokens.containsKey(token)
            when {
                // Full (a phone coming back after a drop still fits: its old place is taken over).
                !back && members.size >= MAX_PHONES - 1 -> {
                    pendingJoins.remove(endpointId)
                    client.rejectConnection(endpointId)
                }
                back -> client.acceptConnection(endpointId, payloads).addOnFailureListener { pendingJoins.remove(endpointId) }
                else -> joinRequests.add(r)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val r = pendingJoins.remove(endpointId)
            joinRequests.removeAll { it.endpointId == endpointId }
            if (result.status.statusCode != ConnectionsStatusCodes.STATUS_OK || r == null || role != GroupRole.HOST) return
            memberIn(Member(endpointId, r.token, r.name))
        }

        override fun onDisconnected(endpointId: String) {
            dropMember(endpointId)
        }

        override fun onBandwidthChanged(endpointId: String, info: BandwidthInfo) {
            val m = members[endpointId] ?: return
            m.quality = info.quality
            if (BuildConfig.DEBUG) Log.d(TAG, "link to ${m.name}: quality ${info.quality}")
            refreshPeople()
        }
    }

    /** Host: a phone is in (or back in), from nearby or from far away. */
    private fun memberIn(m: Member) {
        // A reconnect replaces the old link of the same phone.
        members.values.filter { it.token == m.token }.forEach { dropMember(it.endpointId, quietly = true) }
        members[m.endpointId] = m
        refreshPeople()
        channels[mode]?.onMemberIn(m.endpointId, m.token, m.name)
    }

    private fun dropMember(endpointId: String, quietly: Boolean = false) {
        members.remove(endpointId) ?: return
        if (quietly) {
            if (NetLink.isFar(endpointId)) NetLink.left(endpointId) else runCatching { client.disconnectFromEndpoint(endpointId) }
        }
        channels.values.forEach { it.onMemberOut(endpointId) }
        refreshPeople()
    }

    private fun refreshPeople() {
        people.clear()
        people.add(GroupPerson(hostName, myToken, host = true, quality = BandwidthInfo.Quality.HIGH, mobile = NetLink.mobile))
        members.values.forEach { people.add(GroupPerson(it.name, it.token, host = false, quality = it.quality, far = it.far, mobile = it.mobile)) }
        broadcastGroup()
        readvertiseSoon()
        GroupService.refresh(app)
    }

    private fun groupJson(): JSONObject {
        val ppl = JSONArray()
        people.forEach { ppl.put(JSONObject().put("n", it.name).put("k", it.token).put("h", it.host).put("q", it.quality).put("f", it.far).put("m", it.mobile)) }
        return msg("group")
            .put("seq", ++stateSeq)
            .put("gid", groupId).put("name", groupName).put("host", hostName)
            .put("people", ppl)
            .put("mode", mode.key).put("gen", modeGen).put("opts", opts)
    }

    private fun broadcastGroup() {
        if (role != GroupRole.HOST || members.isEmpty()) return
        send(members.keys, groupPayload(groupJson()))
    }

    // ================================================================== joining (guests)
    fun join(room: GroupRoom) {
        if (active) return
        busyElsewhere()?.let {
            notice = it
            return
        }
        clear()
        role = GroupRole.GUEST
        phase = GroupPhase.JOINING
        groupId = room.groupId
        groupName = room.name
        hostName = room.host
        mode = room.mode
        hostEndpoint = room.endpointId
        leaving = false
        requestConnection(room.endpointId)
    }

    /**
     * Join a group over the internet with its [code] (typed, or from its QR or link). False when it can't be a code.
     * On the same Wi-Fi as the host, it then goes straight between the phones.
     */
    fun joinFar(code: String): Boolean {
        val c = NetLink.codeOf(code) ?: return false
        if (active) {
            notice = if (isHost && c == NetLink.code) "That's your own group's code." else "You're already in $groupName. Leave it first."
            return true
        }
        busyElsewhere()?.let {
            notice = it
            return true
        }
        runCatching { client.stopDiscovery() }
        clear()
        role = GroupRole.GUEST
        phase = GroupPhase.JOINING
        joiningFar = true
        groupName = com.agani.syncup.qr.Qr.syncShown(c)
        hostName = "the host"
        leaving = false
        NetLink.join(c, myToken, myName)
        return true
    }

    private fun requestConnection(endpointId: String) {
        client.requestConnection("$myToken$SEP$myName", endpointId, guestLifecycle)
            .addOnFailureListener { e ->
                if (phase == GroupPhase.JOINING) {
                    notice = friendly(e)
                    backToStart()
                }
            }
    }

    private fun rejoin(room: GroupRoom) {
        if (hostEndpoint == room.endpointId) return
        hostEndpoint = room.endpointId
        requestConnection(room.endpointId)
    }

    fun cancelJoin() {
        hostEndpoint?.takeIf { !NetLink.isFar(it) }?.let { runCatching { client.disconnectFromEndpoint(it) } }
        backToStart()
    }

    private val guestLifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (endpointId != hostEndpoint) return run { client.rejectConnection(endpointId) }
            joinCode = info.authenticationDigits
            client.acceptConnection(endpointId, payloads)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (endpointId != hostEndpoint) return
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    runCatching { client.stopDiscovery() }
                    connectedToHost()
                }
                ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> {
                    notice = "$hostName didn't let you in."
                    backToStart()
                }
                else -> if (phase == GroupPhase.JOINING) {
                    notice = "Couldn't join $groupName. Keep the phones close together and try again."
                    backToStart()
                } else {
                    hostEndpoint = null // try again when the group shows up
                }
            }
        }

        override fun onBandwidthChanged(endpointId: String, info: BandwidthInfo) {
            if (endpointId != hostEndpoint) return
            linkQuality = info.quality
            if (BuildConfig.DEBUG) Log.d(TAG, "link to host: quality ${info.quality}")
        }

        override fun onDisconnected(endpointId: String) {
            if (endpointId != hostEndpoint || leaving || role != GroupRole.GUEST) return
            // The host's phone dropped: whatever plays carries on from what's here; look for the group again.
            hostDropped()
            client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build()).addOnFailureListener { }
            GroupService.refresh(app)
        }
    }

    /** Guest: in the group, or back in it. */
    private fun connectedToHost() {
        val first = phase == GroupPhase.JOINING
        phase = GroupPhase.IN_GROUP
        startPinging()
        if (hostEndpoint?.let { NetLink.isFar(it) } == true) sayMobile()
        if (first) GroupService.start(app) else if (modeOn) channels[mode]?.onLinkUp()
        GroupService.refresh(app)
    }

    /** Guest: the others see whether this phone is on Wi-Fi or mobile data. */
    private fun sayMobile() {
        sendToHost(groupPayload(msg("net").put("m", NetLink.mobile)))
    }

    private fun hostDropped() {
        hostEndpoint = null
        phase = GroupPhase.RECONNECTING
        pinger?.cancel()
        if (modeOn) channels[mode]?.onLinkDown()
    }

    // ================================================================== phones far away
    /** What [NetLink] tells: the same things Nearby does, for phones over the internet or the same Wi-Fi. */
    private val farSide = object : NetLink.Listener {
        override fun onAsked(ep: String, token: String, name: String, digits: String) {
            if (role == GroupRole.HOST) joinRequests.add(GroupJoinRequest(ep, token, name, digits))
        }

        override fun onMember(ep: String, token: String, name: String) {
            if (role != GroupRole.HOST) return
            joinRequests.removeAll { it.endpointId == ep }
            memberIn(Member(ep, token, name).apply {
                quality = BandwidthInfo.Quality.MEDIUM
                far = true
            })
        }

        override fun onHost(ep: String, host: String, group: String, digits: String) {
            if (role != GroupRole.GUEST || phase != GroupPhase.JOINING) return
            hostName = host
            groupName = group
            joinCode = digits
        }

        override fun onIn(ep: String) {
            if (role != GroupRole.GUEST) return
            hostEndpoint = ep
            farFromHost = true
            linkQuality = BandwidthInfo.Quality.MEDIUM
            joiningFar = false
            connectedToHost()
        }

        override fun onOver(why: NetLink.Over) {
            if (role != GroupRole.GUEST) return
            val joining = phase == GroupPhase.JOINING
            val text = when (why) {
                NetLink.Over.NO_GROUP -> "No group has that code now. Ask the host for it again — a code works while their group is on."
                NetLink.Over.FULL -> "$groupName is full ($MAX_PHONES phones)."
                NetLink.Over.CLOSED -> "$hostName isn't letting new people in right now."
                NetLink.Over.DECLINED -> "$hostName didn't let you in."
                NetLink.Over.OFFLINE -> "Couldn't reach the group. Check the internet and try again."
                NetLink.Over.REMOVED -> "$hostName took you out of the group."
                NetLink.Over.ENDED -> "$hostName ended the group."
            }
            if (joining) notice = text.replaceFirstChar { it.uppercase() } else ended = text
            backToStart()
        }

        override fun onGone(ep: String) {
            if (role == GroupRole.HOST) {
                joinRequests.removeAll { it.endpointId == ep }
                dropMember(ep)
            } else if (role == GroupRole.GUEST && ep == hostEndpoint && !leaving) {
                hostDropped()
                GroupService.refresh(app)
            }
        }

        override fun onWay(ep: String, direct: Boolean) {
            val q = if (direct) BandwidthInfo.Quality.HIGH else BandwidthInfo.Quality.MEDIUM
            if (ep == hostEndpoint) {
                farFromHost = !direct
                linkQuality = q
            }
            val m = members[ep] ?: return
            m.quality = q
            m.far = !direct
            refreshPeople()
        }

        override fun onBytes(ep: String, bytes: ByteArray, arrivedNs: Long) = bytesIn(ep, bytes, arrivedNs)

        override fun onFile(ep: String, file: GroupInFile) {
            channels[GroupMode.SHARE]?.onFile(ep, file)
        }

        override fun onTransfer(ep: String, update: PayloadTransferUpdate) {
            channels.values.forEach { it.onTransfer(ep, update) }
        }

        override fun onMobile() {
            if (!inGroup) return
            notice = if (NetLink.mobile) "Switched to mobile data. The group carries on." else "Back on Wi-Fi."
            if (role == GroupRole.HOST) refreshPeople() else sayMobile()
        }
    }

    private fun applyGroup(o: JSONObject) {
        val seq = o.optInt("seq", -1)
        if (seq in 0..lastSeq) return
        lastSeq = seq
        groupId = o.optString("gid", groupId)
        groupName = o.optString("name", groupName)
        hostName = o.optString("host", hostName)
        people.clear()
        o.optJSONArray("people")?.let { a ->
            for (i in 0 until a.length()) {
                val p = a.getJSONObject(i)
                people.add(GroupPerson(p.optString("n"), p.optString("k"), p.optBoolean("h"), p.optInt("q"), p.optBoolean("f"), p.optBoolean("m")))
            }
        }
        opts = o.optJSONObject("opts") ?: JSONObject()
        val newMode = GroupMode.of(o.optString("mode")) ?: mode
        val gen = o.optInt("gen")
        if (!modeOn) {
            // Just in: start whatever the group is doing.
            modeOn = true
            mode = newMode
            modeGen = gen
            modesUsed.add(newMode)
            channels[newMode]?.activate(resume = false)
            openRequest++
        } else if (gen != modeGen) {
            val from = mode
            channels[from]?.deactivate()
            mode = newMode
            modeGen = gen
            if (from != newMode) {
                switched = from to newMode
                main.postDelayed({ if (switched?.second == newMode) switched = null }, 2_600)
            }
            val carryOn = newMode in modesUsed
            modesUsed.add(newMode)
            channels[newMode]?.activate(carryOn)
        }
        GroupService.refresh(app)
    }

    // ================================================================== the clock (guests)
    /**
     * Keep measuring the host's clock: a quick burst at the start, quickly again until a clean
     * (quick) round trip comes back, then every 2 s. Not reset on a reconnect: what plays plays on.
     */
    private fun startPinging() {
        pinger?.cancel()
        pinger = io.launch {
            var n = 0
            while (isActive) {
                main.post { ping() }
                n++
                delay(
                    when {
                        n < 8 -> 120
                        // Over the internet a round trip never gets under 40 ms: enough good ones, then every 2 s.
                        clock.count < 12 || (clock.rttNs > 40_000_000L && !(farFromHost && n > 40)) -> 400
                        else -> 2_000
                    },
                )
            }
        }
    }

    private fun ping() {
        if (hostEndpoint == null || phase != GroupPhase.IN_GROUP) return
        val id = ++pingId
        val now = System.nanoTime()
        pingSent[id] = now
        if (pingSent.size > 50) pingSent.keys.sorted().take(25).forEach { pingSent.remove(it) }
        sendToHost(groupPayload(msg("ping").put("id", id).put("a", now)))
    }

    // ================================================================== messages
    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val arrived = System.nanoTime()
            when (payload.type) {
                Payload.Type.BYTES -> bytesIn(endpointId, payload.asBytes() ?: return, arrived)
                Payload.Type.FILE -> channels[GroupMode.SHARE]?.onFile(endpointId, GroupInFile(payload.id, payload.asFile()?.size ?: -1, payload))
                Payload.Type.STREAM -> readStream(endpointId, payload)
                else -> Unit
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            channels.values.forEach { it.onTransfer(endpointId, update) }
        }
    }

    private fun bytesIn(endpointId: String, bytes: ByteArray, arrived: Long) {
        if (bytes.isEmpty()) return
        val body = bytes.copyOfRange(1, bytes.size)
        when (bytes[0]) {
            CH_GROUP -> onGroupMessage(endpointId, body, arrived)
            // Decide's side channel: before the modes, so it works while any of them runs.
            CH_DECIDE -> Together.onReceive(endpointId, body)
            else -> modeOf(bytes[0])?.let { channels[it] }?.onReceive(endpointId, body, arrived)
        }
    }

    private fun onGroupMessage(endpointId: String, body: ByteArray, arrived: Long) {
        val o = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrNull() ?: return
        if (role == GroupRole.HOST) {
            if (!members.containsKey(endpointId)) return
            when (o.optString("t")) {
                "ping" -> send(
                    endpointId,
                    groupPayload(msg("pong").put("id", o.optInt("id")).put("a", o.optLong("a")).put("b", arrived).put("c", System.nanoTime())),
                )
                "net" -> members[endpointId]?.let {
                    it.mobile = o.optBoolean("m")
                    refreshPeople()
                }
                "bye" -> dropMember(endpointId, quietly = true)
            }
        } else if (role == GroupRole.GUEST) {
            when (o.optString("t")) {
                "pong" -> {
                    val sent = pingSent.remove(o.optInt("id")) ?: return
                    clock.add(sent, o.optLong("b"), o.optLong("c"), arrived)
                    if (BuildConfig.DEBUG && clock.count % 10 == 0) Log.d(TAG, "clock best rtt=%.1fms".format(clock.rttNs / 1e6))
                    if (modeOn) channels[mode]?.onClock()
                    Together.onClock()
                }
                "group" -> applyGroup(o)
                "end" -> {
                    ended = "$hostName ended the group."
                    backToStart()
                }
                "removed" -> {
                    ended = "$hostName took you out of the group."
                    backToStart()
                }
            }
        }
    }

    // ================================================================== leaving / ending
    /** Guest: leave the group (it goes on for the others). */
    fun leave() {
        if (role != GroupRole.GUEST) return
        leaving = true
        sendToHost(groupPayload(msg("bye")))
        backToStart()
    }

    /** Host: end the group for everyone (the host leaving ends it too). */
    fun end() {
        if (role != GroupRole.HOST) return
        val ids = members.keys.toList()
        if (ids.isNotEmpty()) send(ids, groupPayload(msg("end")))
        val near = ids.filter { !NetLink.isFar(it) }
        main.postDelayed({ near.forEach { runCatching { client.disconnectFromEndpoint(it) } } }, 400)
        backToStart()
    }

    fun dismissEnded() {
        ended = null
    }

    private fun backToStart() {
        val wasHost = role == GroupRole.HOST
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
        if (!wasHost) hostEndpoint?.takeIf { !NetLink.isFar(it) }?.let { h -> main.postDelayed({ runCatching { client.disconnectFromEndpoint(h) } }, 400) }
        NetLink.close(end = wasHost)
        channels.values.forEach { runCatching { it.reset() } }
        clear()
        role = GroupRole.NONE
        phase = GroupPhase.IDLE
        GroupService.stop(app)
    }

    private fun clear() {
        heartbeat?.cancel()
        pinger?.cancel()
        readvertise?.let { main.removeCallbacks(it) }
        members.clear()
        pendingJoins.clear()
        knownTokens.clear()
        joinRequests.clear()
        pingSent.clear()
        clock.reset()
        Together.reset() // Decide's "for everyone" follows the group and its clock
        people.clear()
        modesUsed.clear()
        opts = JSONObject()
        groupId = ""
        title = ""
        joinCode = ""
        joiningFar = false
        farFromHost = false
        nearby = true
        hostEndpoint = null
        linkQuality = BandwidthInfo.Quality.UNKNOWN
        switched = null
        switchWanted = false
        inviteWanted = false
        stateSeq = 0
        lastSeq = -1
        modeOn = false
        modeGen = 0
        leaving = false
    }

    // ================================================================== for the modes
    /**
     * A message on [mode]'s channel, ready to send: 32 KB at most (one byte goes to the channel). [bulk]: a piece of
     * something big — far away it waits behind the small messages, and its arrival comes back ([GroupChannel.onTransfer]).
     */
    internal fun payload(mode: GroupMode, body: ByteArray, bulk: Boolean = false): GroupPayload = framed(channelByte(mode), body, bulk)

    /**
     * A big piece (a video's 1 MB) on [mode]'s channel as a Nearby stream: far quicker than 32 KB messages. It
     * arrives at [GroupChannel.onReceive] like a message, once all of it is here.
     */
    internal fun streamPayload(mode: GroupMode, body: ByteArray): GroupPayload {
        val framed = ByteArray(body.size + 1).also {
            it[0] = channelByte(mode)
            System.arraycopy(body, 0, it, 1, body.size)
        }
        return GroupPayload.stream(framed)
    }

    /** A stream comes in as it's sent: read it off the main thread, then hand it to its mode on the main thread. */
    private fun readStream(endpointId: String, payload: Payload) {
        val input = payload.asStream()?.asInputStream() ?: return
        io.launch {
            val bytes = runCatching { input.use { it.readBytes() } }.getOrNull() ?: return@launch
            if (bytes.size < 2) return@launch
            val body = bytes.copyOfRange(1, bytes.size)
            main.post { modeOf(bytes[0])?.let { channels[it] }?.onReceive(endpointId, body, System.nanoTime()) }
        }
    }

    private fun groupPayload(o: JSONObject): GroupPayload = framed(CH_GROUP, o.toString().toByteArray(Charsets.UTF_8))

    /** A message on Decide's side channel ([CH_DECIDE]), ready to send. */
    internal fun decidePayload(body: ByteArray): GroupPayload = framed(CH_DECIDE, body)

    private fun framed(ch: Byte, body: ByteArray, bulk: Boolean = false): GroupPayload =
        GroupPayload.message(ByteArray(body.size + 1).also {
            it[0] = ch
            System.arraycopy(body, 0, it, 1, body.size)
        }, bulk)

    internal fun send(endpoints: Collection<String>, payload: GroupPayload): Boolean {
        if (endpoints.isEmpty()) return true
        val (far, near) = endpoints.partition { NetLink.isFar(it) }
        val sentFar = far.isEmpty() || NetLink.send(far, payload)
        val sentNear = near.isEmpty() || runCatching { client.sendPayload(near, payload.nearby) }
            .onFailure { Log.w(TAG, "send failed", it) }.isSuccess
        return sentFar && sentNear
    }

    internal fun send(endpoint: String, payload: GroupPayload): Boolean = send(listOf(endpoint), payload)

    internal fun sendToHost(payload: GroupPayload): Boolean {
        val h = hostEndpoint ?: return false
        return send(h, payload)
    }

    /** Stop sending [payloadId] to [endpointId]. */
    internal fun cancel(endpointId: String, payloadId: Long) {
        if (NetLink.isFar(endpointId)) NetLink.cancel(endpointId, payloadId) else runCatching { client.cancelPayload(payloadId) }
    }

    /**
     * Host: may one piece go to these two phones in one go? Only phones over the relay: it passes one copy on to
     * everyone it's for, so this phone uploads each song or video once, not once per person.
     */
    internal fun oneCopy(a: String, b: String): Boolean =
        NetLink.isFar(a) && NetLink.isFar(b) && !NetLink.isDirect(a) && !NetLink.isDirect(b)

    /** Host: the guests' endpoint ids. */
    internal fun guestEndpoints(): List<String> = members.keys.toList()

    /** Host: each guest as (endpoint id, token, name). */
    internal fun guestList(): List<Triple<String, String, String>> = members.values.map { Triple(it.endpointId, it.token, it.name) }

    /** Host: that guest's token — the same when they come back after a drop (their endpoint id isn't). */
    internal fun tokenOf(endpointId: String): String? = members[endpointId]?.token

    internal fun nameOf(endpointId: String): String? = if (endpointId == hostEndpoint) hostName else members[endpointId]?.name

    internal fun endpointOf(name: String): String? = members.values.firstOrNull { it.name == name }?.endpointId

    private fun msg(type: String) = JSONObject().put("t", type)

    /** One line for the Tools page / notification. */
    fun statusLine(): String? = when (phase) {
        GroupPhase.IDLE -> null
        GroupPhase.JOINING -> "Joining $groupName"
        GroupPhase.RECONNECTING -> "$groupName · reconnecting…"
        else -> "$groupName · ${mode.label} · ${people.size} phone${if (people.size == 1) "" else "s"}"
    }

    /** The current mode's own line for the notification ("Playing “Evening Walk”"). */
    internal fun modeStatus(): String? = channels[mode]?.statusText()

    private fun isAlready(e: Exception) =
        (e as? ApiException)?.statusCode.let { it == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || it == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING }

    private fun friendly(e: Exception): String {
        val code = (e as? ApiException)?.statusCode ?: return "Something went wrong. Try again."
        return when (code) {
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH, ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADMIN,
            ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_WIFI_STATE, ConnectionsStatusCodes.MISSING_PERMISSION_CHANGE_WIFI_STATE,
            ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_COARSE_LOCATION,
            -> "SyncUp needs the Nearby devices permission to find phones nearby."
            ConnectionsStatusCodes.STATUS_RADIO_ERROR -> "Turn on Bluetooth and Wi-Fi, then try again."
            ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT -> "Already connected."
            else -> "Couldn't connect (code $code). Turn on Bluetooth and Wi-Fi, then try again."
        }
    }
}
