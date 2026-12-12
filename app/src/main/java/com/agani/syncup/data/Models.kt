package com.agani.syncup.data

import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName

/** How the user signs in (v6): the backend treats a missing mode as email (what v5 sends). */
enum class LoginMode(val wire: String, val label: String) {
    EMAIL("email", "Email"),
    PHONE("phone", "Phone"),
    USERNAME("username", "Username"),
}

data class LoginRequest(
    @SerializedName("login_mode") val loginMode: String,
    val login: String,
    val password: String,
    // Binds the session to this install, so the admin can sign out one device.
    @SerializedName("device_id") val deviceId: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
)

/** Self sign-up (only while the admin has "Allow sign-up" on). Email and/or phone, no verification. */
data class SignupRequest(
    val name: String,
    val email: String?,
    val phone: String?,
    val password: String,
    @SerializedName("accept_privacy") val acceptPrivacy: Boolean,
    @SerializedName("device_id") val deviceId: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    /** "2001-04-23" (11 Dec 2026: asked at sign-up; 18+ opens Talk straight in). */
    @SerializedName("date_of_birth") val dateOfBirth: String? = null,
    /** The sign-up tick also agrees to the Talk rules. */
    @SerializedName("talk_rules") val talkRules: Boolean? = null,
)

// Gson skips Kotlin defaults, so every field newer than v5 is nullable (older saved sessions lack them).
data class User(
    val id: String,
    val name: String,
    val email: String,
    val phone: String? = null,
    val username: String? = null,
    val source: String? = null, // admin | partner | self
    // Created or added by a partner (v8): Home keeps to their partner's links. Missing = no.
    @SerializedName("partner_user") val partnerUser: Boolean? = null,
    // Tools → Cloudinary (set by the admin per account): "off", "own" (their own folder) or "all" (everything).
    val cloudinary: String? = null,
    // A support agent: Chat opens the inbox of everyone's chats instead of their own thread (code 16+).
    @SerializedName("chat_agent") val chatAgent: Boolean? = null,
    // About the person (code 16+): asked when Pesu (18+) or Cycle first opens. "YYYY-MM-DD"; "female" / "male" / "other".
    @SerializedName("date_of_birth") val dateOfBirth: String? = null,
    val gender: String? = null,
    // A TV is signed in to this account (code 16+): Tools → Remote shows.
    @SerializedName("has_tv") val hasTv: Boolean? = null,
) {
    /** Tools → Cloudinary is shown. */
    val hasCloudinary: Boolean get() = cloudinary == "own" || cloudinary == "all"
    /** What the user signs in with, for display: email, else phone, else @username. */
    val loginLabel: String
        get() = email.ifBlank { phone?.takeIf { it.isNotBlank() }?.let(::formatPhone) ?: username?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "" }
}

/** "+919876543210" → "+91 98765 43210" (anything else is shown as stored). */
fun formatPhone(raw: String): String =
    if (raw.length == 13 && raw.startsWith("+91")) "+91 ${raw.substring(3, 8)} ${raw.substring(8)}" else raw

/** Add / change email or phone (needs the current password) or set the username. Null = unchanged. */
data class ProfileUpdateRequest(
    val name: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val username: String? = null,
    @SerializedName("current_password") val currentPassword: String? = null,
)

data class ProfileResponse(val success: Boolean = false, val user: User? = null)

data class UsernameCheckResponse(
    val available: Boolean = false,
    val username: String? = null,
    val message: String? = null,
)

/** A partner (e.g. GSTSync) that added this user. Only enabled partners reach the user. */
data class PartnerDto(
    val id: String = "",
    val partner: String = "",
    val status: String = "", // not_enabled | enabled | disabled | suspended
    @SerializedName("added_at") val addedAt: String? = null,
    @SerializedName("locked_until") val lockedUntil: String? = null,
)

data class PartnersResponse(val partners: List<PartnerDto>? = null)

data class PartnerEnableRequest(val password: String)

data class PartnerResult(val success: Boolean = false, val partner: PartnerDto? = null)

/** Every install checks in on launch (signed in or not). */
data class DeviceHelloRequest(
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("device_secret") val deviceSecret: String?,
    @SerializedName("fcm_token") val fcmToken: String?,
    @SerializedName("app_version") val appVersion: String,
    @SerializedName("os_version") val osVersion: String,
    val locale: String,
    @SerializedName("time_zone") val timeZone: String,
    @SerializedName("device_model") val deviceModel: String,
    @SerializedName("webview_version") val webviewVersion: String,
    @SerializedName("install_source") val installSource: String,
    @SerializedName("notifications_allowed") val notificationsAllowed: Boolean,
    @SerializedName("updates_enabled") val updatesEnabled: Boolean,
    /** Seconds SyncUp has been open on this phone (Share usage time on); left out (null) when it's off. */
    @SerializedName("usage_seconds") val usageSeconds: Long? = null,
    /** A TV (SyncUp's TV mode): the account then gets Tools → Remote on its phones. */
    val tv: Boolean? = null,
)

/** The usage time heartbeat (see UsageTime): this phone's total so far, and whether SyncUp is open now. */
data class DeviceBeatRequest(
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("device_secret") val deviceSecret: String,
    @SerializedName("usage_seconds") val usageSeconds: Long?,
    val open: Boolean,
)

data class DeviceHelloResponse(
    val success: Boolean = false,
    @SerializedName("device_secret") val deviceSecret: String? = null,
    // The websites switched on for this install and their page tokens (the user's when signed in,
    // this phone's own when not), and the Notifications badge.
    @SerializedName("token_sites") val tokenSites: List<TokenSite>? = null,
    // Links with an "append to User-Agent" value, as {url, append} (this phone's switched-on links).
    @SerializedName("ua_rules") val uaRules: List<UaRule>? = null,
    @SerializedName("notifications_new") val notificationsNew: Int? = null,
)

/**
 * A website the admin switched "Give SyncUp token" on for, and the token it gets as
 * window.SyncUp.token — a different one per website. [host] is lower-case, without "www.".
 */
data class TokenSite(val host: String? = null, val token: String? = null)

/**
 * A SyncUp link with an "append to User-Agent" value. A tab that starts at [url] carries [append]
 * on the end of its User-Agent for the tab's whole life (see [com.agani.syncup.browser.UaTokens]).
 */
data class UaRule(val url: String? = null, val append: String? = null)

// ---------------------------------------------------------------- notifications page
/** One push on the Notifications page (GET /notifications). */
data class NotificationItem(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val image: String? = null,
    @SerializedName("sent_at") val sentAt: String = "",
    val kind: String = "",      // syncup | partner | site | reminder | partners
    val sender: String = "",    // "SyncUp", a partner's name, a website…
    @SerializedName("link_url") val linkUrl: String? = null,
    @SerializedName("link_title") val linkTitle: String? = null,
    @SerializedName("open_in") val openIn: String? = null,
    val type: String? = null,
    val read: Boolean = false,
)

data class NotificationsResponse(
    val items: List<NotificationItem>? = null,
    @SerializedName("has_more") val hasMore: Boolean = false,
    @SerializedName("new_count") val newCount: Int = 0,
)

data class NotificationsReadRequest(val ids: List<String>? = null, val all: Boolean? = null)

data class NotificationsCountResponse(@SerializedName("new_count") val newCount: Int = 0)

data class DeviceUnregisterRequest(@SerializedName("device_id") val deviceId: String)

// ---------------------------------------------------------------- browser sync
/** One synced item: kind is bookmark | history | shortcut | setting. */
data class SyncChange(
    val kind: String,
    val key: String,
    val data: JsonObject?,
    @SerializedName("updated_ms") val updatedMs: Long,
    val deleted: Boolean,
    /** People: a list someone else shared with me (its server id) — null for my own (the server finds my own
     *  shared lists by their list). */
    val space: Long? = null,
    /** From the server, in a shared list: who changed it last ("Added by Amma"). */
    val by: String? = null,
    @SerializedName("by_id") val byId: Long? = null,
)

/** People: one shared list in a sync answer — who owns it, my role, and what changed in it since my cursor. */
data class SpaceSyncDto(
    val id: Long = 0,
    val kind: String = "",
    val list: String = "",
    val name: String = "",
    val owner: Long = 0,
    @SerializedName("owner_name") val ownerName: String = "",
    val mine: Boolean = false,
    /** owner, edit, view, busy (calendars), dates / all (Cycle). */
    val role: String = "",
    val groups: List<Long>? = null,
    val cursor: String? = null,
    val full: Boolean = false,
    val changes: List<SyncChange>? = null,
)

data class SyncTab(val title: String? = null, val url: String? = null)

/** This phone's Sync switches (Settings → Sync), shown to the admin per device. */
data class SyncStateDto(val enabled: Boolean, val types: List<String>)

data class TabsSnapshot(
    @SerializedName("device_name") val deviceName: String,
    val tabs: List<SyncTab>,
    val state: SyncStateDto? = null,
)

data class BrowserSyncRequest(
    @SerializedName("device_id") val deviceId: String,
    val since: String,
    val changes: List<SyncChange>,
    val tabs: TabsSnapshot?,
    /** Only these kinds come back (each feature keeps its own cursor); null = all. */
    val kinds: List<String>? = null,
    /** People: the shared lists this feature knows, each with its own cursor (empty = none yet). */
    val spaces: Map<String, String>? = null,
)

/** Another phone of the same user, with its open Normal tabs. */
data class OtherDevice(
    @SerializedName("device_id") val deviceId: String? = null,
    @SerializedName("device_name") val deviceName: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
    val tabs: List<SyncTab>? = null,
)

data class BrowserSyncResponse(
    val cursor: String? = null,
    val changes: List<SyncChange>? = null,
    val spaces: List<SpaceSyncDto>? = null,
    @SerializedName("other_devices") val otherDevices: List<OtherDevice>? = null,
)

data class UrlItem(
    val id: String,
    val title: String,
    val url: String,
    val icon: String? = null,
    val description: String? = null,
    // Where the link comes from, for grouping on the Work home: "partner" or "admin" (null = admin),
    // and the partner's display name ("GSTSync"). Optional until the backend sends them.
    val source: String? = null,
    @SerializedName("source_name") val sourceName: String? = null,
    // One of the admin's general links — for everyone, signed in or not; grouped as "For everyone".
    val general: Boolean = false,
    // The picked icon's colour (blank = blue). With no icon the app shows the website's own icon.
    val color: String? = null,
)

data class LoginResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String? = null,
    val user: User,
    val urls: List<UrlItem> = emptyList(),
)

data class ChangePasswordRequest(
    @SerializedName("current_password") val currentPassword: String,
    @SerializedName("new_password") val newPassword: String,
)

data class DeviceRegisterRequest(
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("fcm_token") val fcmToken: String,
    val platform: String = "android",
    @SerializedName("app_version") val appVersion: String? = null,
)

data class AnnouncementDto(
    val active: Boolean = false,
    val title: String = "",
    val message: String = "",
    // When true, show a full-screen announcement (like the update screen) instead of the banner.
    val fullscreen: Boolean = false,
    // Full-screen only: no dismiss button; shows every launch (maintenance/outage notice).
    val blocking: Boolean = false,
)

data class ConfigResponse(
    @SerializedName("min_supported_version") val minSupportedVersion: Int = 0,
    @SerializedName("support_email") val supportEmail: String = "",
    @SerializedName("support_phone") val supportPhone: String = "",
    @SerializedName("privacy_policy_url") val privacyPolicyUrl: String = "",
    // Global on/off for the in-app chat button (users + support agents).
    @SerializedName("chat_enabled") val chatEnabled: Boolean = true,
    // Live stations on/off for everyone, signed in or not (the admin's Radio page): the Live stations tab in Radio.
    @SerializedName("radio_enabled") val radioEnabled: Boolean = false,
    // Pesu (anonymous chat): one switch; its rules and the child-safety standards are web pages.
    @SerializedName("pesu_enabled") val pesuEnabled: Boolean = true,
    @SerializedName("pesu_terms_url") val pesuTermsUrl: String = "",
    @SerializedName("child_safety_url") val childSafetyUrl: String = "",
    // SyncUp Live: the relay's WebSocket address ("" = none — features poll as before).
    @SerializedName("live_url") val liveUrl: String = "",
    // "Allow sign-up" on the admin's Config page — shows "Create account" on the sign-in sheet.
    @SerializedName("signup_enabled") val signupEnabled: Boolean = false,
    val announcement: AnnouncementDto? = null,
)

/** A live radio station (GET /radio/channels). */
data class RadioChannel(
    val id: String = "",
    val name: String = "",
    @SerializedName("stream_url") val streamUrl: String = "",
    // The station's live socket for now-playing and listeners (v8). Blank or missing = keep polling.
    @SerializedName("ws_url") val wsUrl: String? = null,
    @SerializedName("now_playing") val nowPlaying: String = "",
    val listeners: Int = 0,
    // Station files (v8), in the "stations" list only. The key stays the same when AudioSync restarts or gets
    // a new address, so a download or song can carry on; the address itself changes.
    val key: String = "",
    @SerializedName("radio_on_air") val radioOnAir: Boolean = true,
    @SerializedName("files_enabled") val filesEnabled: Boolean = false,
    @SerializedName("files_protected") val filesProtected: Boolean = false,
    @SerializedName("files_url") val filesUrl: String = "",
    // The station on its own Wi-Fi (v8): a faster way there for a phone on that Wi-Fi, used only after the PC at
    // that address answers with this ID. Blank = none.
    @SerializedName("station_id") val stationId: String = "",
    @SerializedName("lan_url") val lanUrl: String = "",
)

/** One message from a station's live socket (see music/RadioLive.kt). */
data class StationLiveMessage(
    val type: String? = null,
    val title: String? = null,
    val listeners: Int? = null,
    val playing: Boolean? = null,
)

data class RadioChannelsResponse(
    val enabled: Boolean = false,
    /** Stations with the radio on air (what apps up to 7.1 list). */
    val channels: List<RadioChannel> = emptyList(),
    /** Everything on offer now, including stations sharing files with the radio off (v8). */
    val stations: List<RadioChannel> = emptyList(),
)

/** SyncUp's own songs (Music → Online): the admin's MP3s at Cloudinary, each played through its link on the server. */
data class OwnSongsResponse(val songs: List<OwnSongDto> = emptyList())

data class OwnSongDto(
    val id: Long = 0,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerializedName("duration_ms") val durationMs: Long = 0,
    /** "timed", "plain" or "" — the lyrics inside the file (the player reads them from it). */
    val lyrics: String = "",
    @SerializedName("cover_url") val coverUrl: String = "",
    /** The server's link: it counts a play and sends the player on to the file. */
    @SerializedName("play_url") val playUrl: String = "",
    @SerializedName("added_ms") val addedMs: Long = 0,
    /** "released" or "demos": which of the admin's two sets it's in (Music → Online opens on Released). */
    val set: String = "released",
    /** The MP3's version at Cloudinary: a new one when the admin replaces it (the kept copy is then fetched again). */
    val version: String = "",
)

/** One listen of an own song: "play" (30 s listened, or the whole song if shorter; [first] = the first on this phone)
 *  or "finish" (that play reached the end); [at] = when, in ms (plays heard offline are sent later). */
data class SongPlayReport(val song: Long, val kind: String, val first: Boolean = false, val at: Long = 0)

data class SongPlaysRequest(val plays: List<SongPlayReport>)

data class SongPlaysResponse(val ok: Boolean = false, val counted: Int = 0)

/** Delivery receipt the app sends back: event is "synced" (downloaded) or "fired" (shown). */
data class ReminderAckRequest(
    @SerializedName("device_id") val deviceId: String,
    val event: String,
    @SerializedName("reminder_ids") val reminderIds: List<String>,
)

/** Response of GET /sync — one call that refreshes user details, links, chat badge and config. */
data class SyncResponse(
    val user: User,
    val urls: List<UrlItem> = emptyList(),
    @SerializedName("chat_unread") val chatUnread: Int = 0,
    val config: ConfigResponse = ConfigResponse(),
    // Partners that added this user and wait to be enabled (badge on the Partners rows).
    @SerializedName("partners_waiting") val partnersWaiting: Int = 0,
    // Partner connections of any status — the Partners page is shown only when there's one.
    @SerializedName("partner_count") val partnerCount: Int = 0,
    // Websites switched on for this user and their page tokens (window.SyncUp.token).
    @SerializedName("token_sites") val tokenSites: List<TokenSite>? = null,
    // Links with an "append to User-Agent" value, as {url, append} (this user's switched-on links).
    @SerializedName("ua_rules") val uaRules: List<UaRule>? = null,
    // Pushes not opened yet — the Notifications bell.
    @SerializedName("notifications_new") val notificationsNew: Int = 0,
)

/** A partner verification prompt shown on the phone (GET /action/{id}). */
data class ActionParams(
    val code: String? = null,          // type = otp
    val length: Int? = null,           // type = code
    val numbers: List<String>? = null, // type = number
    val body: String? = null,                              // type = notice — full text to read
    @SerializedName("cta_url") val ctaUrl: String? = null, // type = notice — optional button link
    @SerializedName("cta_label") val ctaLabel: String? = null,
    @SerializedName("approve_label") val approveLabel: String? = null, // type = approve
    @SerializedName("reject_label") val rejectLabel: String? = null,
)

data class ActionDto(
    val id: String = "",
    val type: String = "",             // otp | code | number | notice | approve
    val title: String = "",
    val message: String = "",
    val params: ActionParams = ActionParams(),
    val status: String = "pending",
)

data class ActionEnvelope(val action: ActionDto? = null)

/** Body for POST /action/{id}/respond — the code entered or number selected. */
data class ActionRespondRequest(val value: String)

/** Minimal success response for endpoints that just acknowledge. */
data class SimpleOk(val success: Boolean = false)

/** Response of GET chat/unread — count of unread admin messages (drives the chat badge). */
data class ChatUnreadResponse(val count: Int = 0, val last: ChatLastDto? = null)

/** The chat with admin's newest message (Talk lists "SyncUp Support" by it). [sender]: "user" or "admin". */
data class ChatLastDto(
    val body: String = "",
    val sender: String = "user",
    val image: Boolean = false,
    @com.google.gson.annotations.SerializedName("at_ms") val atMs: Long = 0,
)

/** A reminder authored on the server, fired locally on the device via AlarmManager. */
data class ReminderDto(
    val id: String,
    val title: String = "",
    val body: String = "",
    @SerializedName("link_url") val linkUrl: String = "",
    @SerializedName("link_title") val linkTitle: String = "",
    @SerializedName("image_url") val imageUrl: String = "",
    @SerializedName("scheduled_at_ms") val scheduledAtMs: Long = 0L,
    val recurrence: String = "once", // once | daily | interval
    // "Repeat N times" mode: gap between fires (ms) and total fire count (0 = unlimited).
    @SerializedName("repeat_interval_ms") val repeatIntervalMs: Long = 0L,
    @SerializedName("repeat_count") val repeatCount: Int = 0,
)

/** The home page's shortcut catalogue (GET shortcuts, no sign-in). [version] unchanged → 304. */
/** GET general-links: the admin's links for everyone (a signed-out phone's SyncUp section). */
data class GeneralLinksResponse(
    val version: String = "",
    val links: List<UrlItem> = emptyList(),
)

data class DnsCatalogResponse(
    val version: String = "",
    val services: List<DnsServiceDto> = emptyList(),
)

data class DnsServiceDto(
    val id: Long = 0,
    val name: String = "",
    val address: String = "",
    val description: String = "",
)

data class ShortcutCatalogResponse(
    val version: String = "",
    val categories: List<ShortcutCategoryDto> = emptyList(),
)

data class ShortcutCategoryDto(
    val id: Long = 0,
    val name: String = "",
    val shortcuts: List<HomeShortcutDto> = emptyList(),
)

data class HomeShortcutDto(
    val id: Long = 0,
    val title: String = "",
    val url: String = "",
)
