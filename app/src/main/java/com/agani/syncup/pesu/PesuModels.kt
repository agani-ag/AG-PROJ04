package com.agani.syncup.pesu

import com.google.gson.annotations.SerializedName

/** This phone's Pesu ID. [code] is the 8 characters, [shown] the same as ABCD-EFGH. [account]: tied to the sign-in. */
data class PesuMeDto(
    val code: String = "",
    val shown: String = "",
    val name: String = "",
    @SerializedName("requests_first") val requestsFirst: Boolean = false,
    val findable: Boolean = true,
    val account: Boolean = false,
    val banned: Boolean = false,
    /** False: the ID made with the account (3 Dec 2026) — the rules aren't agreed yet (Welcome shows it, ready). */
    val agreed: Boolean = true,
    /** Switched on: 18+ by the account's date of birth (an account's ID is off until then). */
    val active: Boolean = true,
    /** Battery sharing (TalkBattery): "" off, "people" = my People connections, "chats" = everyone I chat with. */
    @SerializedName("battery_share") val batteryShare: String = "",
    /** Locked chats (TalkLock): a Talk chat PIN is set. */
    @SerializedName("lock_pin") val lockPin: Boolean = false,
    /** Talk calls are switched on (admin); an older server says nothing: no call buttons. */
    val calls: Boolean = false,
    /** Who can call me: "" everyone I chat with · "people" my People connections · "off" nobody. */
    @SerializedName("calls_from") val callsFrom: String = "",
)

/**
 * Their battery in a 1:1 chat's header and info page (TalkBattery): [level] + [charging] as of [atMs]; or only
 * [hint] — they share it with me, but I don't share mine (the fair-swap invite). Null in the chat: nothing to show.
 */
data class PesuBatteryDto(
    val level: Int? = null,
    val charging: Boolean = false,
    @SerializedName("at_ms") val atMs: Long = 0,
    val hint: Boolean = false,
)

/** Someone else. [gone]: suspended, can't get messages. */
data class PesuPersonDto(
    val code: String = "",
    val shown: String = "",
    val name: String = "",
    val gone: Boolean = false,
    /** When they last used Talk (to the minute): "Last seen …" while they aren't online. */
    @SerializedName("last_seen_ms") val lastSeenMs: Long = 0,
) {
    /** "SYNC-XS7Q-YZSC": how a Talk ID is shown (type it in SyncUp's search to message them). */
    val syncId: String get() = com.agani.syncup.qr.Qr.syncShown(shown.ifBlank { code })
    val label: String get() = name.ifBlank { syncId }
}

/** A photo, video or voice note (Cloudinary). */
data class PesuMediaDto(
    val kind: String = "image",
    val url: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val seconds: Double? = null,
    /** A file: its name and size. */
    val name: String? = null,
    val bytes: Long? = null,
    /** A GIF: a picture that moves (sent as it is), or an MP4 that plays like one (looped, silent, no controls). */
    val gif: Boolean = false,
)

/**
 * The message a reply answers, shown as a quote in the bubble (tap = jump to it). [gone]: "deleted" or "unavailable"
 * (then only [id] is set). [mine]: I wrote the original.
 */
data class PesuQuoteDto(
    val id: Long = 0,
    val gone: String? = null,
    val mine: Boolean = false,
    val code: String = "",
    val name: String = "",
    val text: String = "",
    val kind: String? = null,
    val gif: Boolean = false,
    val url: String? = null,
    val file: String? = null,
    val seconds: Double? = null,
)

/** One emoji on a message and who put it there (their Talk IDs, oldest first). */
data class PesuReactionDto(val emoji: String = "", val who: List<String> = emptyList())

data class PesuMessageDto(
    val id: Long = 0,
    val mine: Boolean = false,
    val text: String = "",
    val media: PesuMediaDto? = null,
    @SerializedName("at_ms") val atMs: Long = 0,
    /** Its words were changed after sending. */
    val edited: Boolean = false,
    /** A group chat's message (Talk → Groups): who sent it (their People name), and whether I blocked them. */
    val from: PesuFromDto? = null,
    val blocked: Boolean = false,
    /** A reply: the message it answers. */
    val reply: PesuQuoteDto? = null,
    val reactions: List<PesuReactionDto>? = null,
    /** Mine, and the other person deleted it on their side (user, 11 Dec 2026): "Deleted by …" under it. */
    @SerializedName("peer_deleted") val peerDeleted: Boolean = false,
)

/** Who sent a group chat's message: their account, Talk ID and People name. */
data class PesuFromDto(val account: Long = 0, val code: String = "", val name: String = "")

/**
 * A People group as a Talk group chat (GET pesu/groups): [onTalk] of its [members] can chat; [owner] = I'm the
 * group's Owner (I can delete anyone's message); [muted] = no notifications from it.
 */
data class PesuGroupDto(
    val id: Long = 0,
    val name: String = "",
    val icon: String = "home",
    val colour: String = "orange",
    val owner: Boolean = false,
    @SerializedName("on_talk") val onTalk: Int = 0,
    val members: Int = 0,
    val last: PesuMessageDto? = null,
    val unread: Int = 0,
    @SerializedName("at_ms") val atMs: Long = 0,
    val muted: Boolean = false,
)

/** Someone in a group chat's People group: on Talk (with their Talk ID and read mark), or not (never why). */
data class PesuGroupMemberDto(
    val account: Long = 0,
    val name: String = "",
    val owner: Boolean = false,
    val me: Boolean = false,
    @SerializedName("on_talk") val onTalk: Boolean = false,
    val code: String = "",
    val read: Long = 0,
)

data class PesuGroupsResponse(val groups: List<PesuGroupDto>? = null)

data class PesuGroupThreadResponse(
    val group: PesuGroupDto? = null,
    val members: List<PesuGroupMemberDto>? = null,
    /** My account id (a live message's "mine" is worked out from it). */
    val me: Long = 0,
    @SerializedName("blocked_codes") val blockedCodes: List<String>? = null,
    val messages: List<PesuMessageDto>? = null,
    @SerializedName("has_more") val hasMore: Boolean = false,
)

/**
 * A chat. [state]: "open", "request" (waiting for them to accept — or for me, in Requests), "declined".
 * [iAsked]: I started it. [peerRead]: the newest of my messages they've seen (✓✓).
 */
data class PesuChatDto(
    val id: Long = 0,
    val state: String = "open",
    @SerializedName("i_asked") val iAsked: Boolean = false,
    val via: String = "id",
    val peer: PesuPersonDto = PesuPersonDto(),
    val blocked: Boolean = false,
    val last: PesuMessageDto? = null,
    val unread: Int = 0,
    @SerializedName("at_ms") val atMs: Long = 0,
    @SerializedName("peer_read") val peerRead: Long = 0,
    /** They reacted to one of my messages after the last message: "Kavi reacted ❤️ to …" (no unread count). */
    val reacted: PesuReactedDto? = null,
    /** Their battery (only in a chat's own answer, not the list). */
    @SerializedName("peer_battery") val peerBattery: PesuBatteryDto? = null,
    /** I locked it (TalkLock): out of the list until opened; its notifications say only "1 new message". */
    val locked: Boolean = false,
    /** May I call them (only in a chat's own answer, not the list). */
    val call: com.agani.syncup.calls.CanCallDto? = null,
)

data class PesuReactedDto(
    val code: String = "",
    val emoji: String = "",
    val text: String = "",
    val kind: String? = null,
    @SerializedName("at_ms") val atMs: Long = 0,
)

/** Search across Talk (GET pesu/search): chats by name / ID, group chats by name, and messages. */
data class PesuSearchResponse(
    val chats: List<PesuChatDto> = emptyList(),
    val groups: List<PesuGroupDto> = emptyList(),
    val messages: List<PesuFoundDto> = emptyList(),
)

/** A message found by search: in a 1:1 chat ([chat]) or a group chat ([group]). */
data class PesuFoundDto(
    val chat: Long? = null,
    val group: Long? = null,
    val title: String = "",
    val id: Long = 0,
    val text: String = "",
    val kind: String? = null,
    val name: String? = null,
    val mine: Boolean = false,
    @SerializedName("from_name") val fromName: String = "",
    @SerializedName("at_ms") val atMs: Long = 0,
)

data class PesuMeResponse(val me: PesuMeDto? = null, @SerializedName("can_find") val canFind: Boolean = false)

/** POST pesu/start: the ID, and (signed out) its secret key — shown once, kept on the phone. */
data class PesuStartResponse(val me: PesuMeDto? = null, val key: String? = null)

data class PesuChatsResponse(
    val chats: List<PesuChatDto> = emptyList(),
    val requests: List<PesuChatDto> = emptyList(),
    val me: PesuMeDto? = null,
    @SerializedName("can_find") val canFind: Boolean = false,
    /** Unread messages in my People groups' chats (Talk → Groups), for the Talk tile's count. */
    @SerializedName("group_unread") val groupUnread: Int = 0,
)

data class PesuChatResponse(val chat: PesuChatDto? = null)

data class PesuThreadResponse(
    val chat: PesuChatDto? = null,
    val messages: List<PesuMessageDto> = emptyList(),
    @SerializedName("has_more") val hasMore: Boolean = false,
)

data class PesuSentResponse(val message: PesuMessageDto? = null, val chat: PesuChatDto? = null)

data class PesuBlockedResponse(val blocked: List<PesuPersonDto> = emptyList())
