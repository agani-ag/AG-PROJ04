package com.agani.syncup.data

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** Backend interface — see docs/api-contract.md. Extended as the backend grows. */
interface ApiService {
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): LoginResponse

    /** Self sign-up — same response as login. 403 while sign-up is off, 409 when already registered. */
    @POST("auth/signup")
    suspend fun signup(@Body body: SignupRequest): LoginResponse

    /** Revoke this session's token on the server (sign-out). */
    @POST("auth/logout")
    suspend fun logout(@Header("Authorization") auth: String): SimpleOk

    /** Add / change email or phone (current password required) and set the username. */
    @POST("account/profile")
    suspend fun updateProfile(@Header("Authorization") auth: String, @Body body: ProfileUpdateRequest): ProfileResponse

    /** Date of birth and gender (changeable any time) — about/AboutYou.kt. */
    @POST("account/about")
    suspend fun aboutUpdate(@Header("Authorization") auth: String, @Body body: com.google.gson.JsonObject): ProfileResponse

    /** Live "is this username free?" while typing. */
    @GET("account/username-check")
    suspend fun usernameCheck(@Header("Authorization") auth: String, @Query("u") username: String): UsernameCheckResponse

    /** Partners that added this user, with their status. */
    @GET("account/partners")
    suspend fun partners(@Header("Authorization") auth: String): PartnersResponse

    /** Enable a partner with the password that partner gave the user (5 wrong tries → 15-min wait). */
    @POST("account/partners/{id}/enable")
    suspend fun enablePartner(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Body body: PartnerEnableRequest,
    ): PartnerResult

    @POST("account/partners/{id}/disable")
    suspend fun disablePartner(@Header("Authorization") auth: String, @Path("id") id: String): PartnerResult

    /** Install check-in (launch + FCM token change). Auth optional: with it the account is attached. */
    @POST("device/hello")
    suspend fun deviceHello(@Header("Authorization") auth: String?, @Body body: DeviceHelloRequest): DeviceHelloResponse

    /** Usage time heartbeat: every 30 s while SyncUp is open, and once as it closes (Share usage time on). */
    @POST("device/beat")
    suspend fun deviceBeat(@Body body: DeviceBeatRequest): SimpleOk

    /** Sign-out: detach the account from this install (it keeps public broadcasts). */
    @POST("devices/unregister")
    suspend fun deviceUnregister(@Header("Authorization") auth: String, @Body body: DeviceUnregisterRequest): SimpleOk

    /** Browser sync: upload local changes, download the account's changes since the cursor. */
    @POST("browser/sync")
    suspend fun browserSync(@Header("Authorization") auth: String, @Body body: BrowserSyncRequest): BrowserSyncResponse

    /** People and Talk's group chats (people/…, pesu/groups/…): plain JSON, read with Gson by the caller. */
    @GET
    suspend fun getJson(@Header("Authorization") auth: String, @retrofit2.http.Url url: String,
                        @retrofit2.http.QueryMap query: Map<String, String> = emptyMap()): com.google.gson.JsonObject

    @POST
    suspend fun postJson(@Header("Authorization") auth: String, @retrofit2.http.Url url: String,
                         @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** Settings → Delete synced data (this phone keeps its own copy). */
    @POST("browser/sync/delete")
    suspend fun browserSyncDelete(@Header("Authorization") auth: String): SimpleOk

    /** Re-fetch the current user's link list (used by pull-to-refresh / refresh button). */
    @GET("account/urls")
    suspend fun urls(@Header("Authorization") auth: String): List<UrlItem>


    /** Combined refresh: user details + links + chat badge + config in one call. */
    @GET("sync")
    suspend fun sync(@Header("Authorization") auth: String): SyncResponse

    @POST("account/change-password")
    suspend fun changePassword(
        @Header("Authorization") auth: String,
        @Body body: ChangePasswordRequest,
    )

    /** User-initiated account deletion: the server erases the account and everything kept for it, for good. */
    @POST("account/delete")
    suspend fun deleteAccount(@Header("Authorization") auth: String)

    /** Server-driven config: version gate, announcement, support email. Unauthenticated. */
    @GET("config")
    suspend fun config(): ConfigResponse

    /** The home page's shortcut catalogue, for everyone. Sending the version we have → 304 when unchanged. */
    @GET("dns")
    suspend fun dns(@Query("v") version: String?): retrofit2.Response<DnsCatalogResponse>

    @GET("shortcuts")
    suspend fun shortcuts(@Query("v") version: String?): retrofit2.Response<ShortcutCatalogResponse>

    /** The admin's general links, for everyone (signed out: the SyncUp section). Sending the version we have → 304. */
    @GET("general-links")
    suspend fun generalLinks(@Query("v") version: String?): retrofit2.Response<GeneralLinksResponse>

    /** Live radio channels for everyone, signed in or not (empty when the admin has Radio off). */
    @GET("radio/channels")
    suspend fun radioChannels(): RadioChannelsResponse

    /** SyncUp's own songs (Music → Online), for everyone, signed in or not; newest first. */
    @GET("songs")
    suspend fun ownSongs(): OwnSongsResponse

    /** Own songs' plays heard on this phone (kept until sent; see music/SongPlays.kt). No account, no phone ID. */
    @POST("songs/played")
    suspend fun songsPlayed(@Body body: SongPlaysRequest): SongPlaysResponse

    /** Register this device's FCM token for push. */
    @POST("devices/register")
    suspend fun deviceRegister(
        @Header("Authorization") auth: String,
        @Body body: DeviceRegisterRequest,
    )

    /** Reminders for the current user (+ broadcasts). Scheduled locally on the device.
     *  device_id lets the backend record this device's last reminder-sync time. */
    @GET("reminders")
    suspend fun reminders(
        @Header("Authorization") auth: String,
        @Query("device_id") deviceId: String,
    ): List<ReminderDto>

    /** Report reminder delivery back to the backend (synced / fired). */
    @POST("reminders/ack")
    suspend fun ackReminders(
        @Header("Authorization") auth: String,
        @Body body: ReminderAckRequest,
    )

    /** Fetch a partner verification prompt to render on the phone. */
    @GET("action/{id}")
    suspend fun getAction(@Header("Authorization") auth: String, @Path("id") id: String): ActionEnvelope

    /** Submit the user's response (entered code / selected number) to a verification prompt. */
    @POST("action/{id}/respond")
    suspend fun respondAction(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Body body: ActionRespondRequest,
    ): SimpleOk

    /** Unread admin-message count for the chat button badge. */
    @GET("chat/unread")
    suspend fun chatUnread(@Header("Authorization") auth: String): ChatUnreadResponse

    // ---- Chat with admin, native (chat/ChatStore.kt): the person's thread, and the support agents' inbox ----
    @GET("chat/thread")
    suspend fun chatThread(
        @Header("Authorization") auth: String,
        @Query("after") after: Long? = null,
        @Query("before") before: Long? = null,
    ): com.agani.syncup.chat.ChatThreadDto

    /** Edit ({body}) or delete one of my messages in my chat with admin — [action] "edit" / "delete". */
    @POST("chat/messages/{id}/{action}")
    suspend fun chatMessageChange(@Header("Authorization") auth: String, @Path("id") id: Long, @Path("action") action: String,
                                  @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** Support: edit or delete one of support's messages in someone's chat. */
    @POST("chat/inbox/{account}/messages/{id}/{action}")
    suspend fun chatInboxMessageChange(@Header("Authorization") auth: String, @Path("account") account: Long, @Path("id") id: Long,
                                       @Path("action") action: String, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** Talk: edit ({text}) or delete one of my messages — deleted for both, for good. */
    @POST("pesu/chats/{chat}/messages/{id}/{action}")
    suspend fun pesuMessageChange(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("chat") chat: Long,
                                  @Path("id") id: Long, @Path("action") action: String,
                                  @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    @POST("chat/send")
    suspend fun chatSend(@Header("Authorization") auth: String, @Body body: com.google.gson.JsonObject): com.agani.syncup.chat.ChatSentDto

    @POST("chat/typing")
    suspend fun chatTyping(@Header("Authorization") auth: String): com.google.gson.JsonObject

    @POST("chat/image")
    suspend fun chatImage(@Header("Authorization") auth: String): com.agani.syncup.chat.ChatUploadDto

    @GET("chat/inbox")
    suspend fun chatInbox(@Header("Authorization") auth: String): com.agani.syncup.chat.InboxDto

    @GET("chat/inbox/people")
    suspend fun chatPeople(@Header("Authorization") auth: String, @Query("q") q: String? = null): com.agani.syncup.chat.PeopleDto

    @GET("chat/inbox/{id}")
    suspend fun chatInboxThread(
        @Header("Authorization") auth: String,
        @Path("id") id: Long,
        @Query("after") after: Long? = null,
        @Query("before") before: Long? = null,
    ): com.agani.syncup.chat.ChatThreadDto

    @POST("chat/inbox/{id}/reply")
    suspend fun chatReply(@Header("Authorization") auth: String, @Path("id") id: Long, @Body body: com.google.gson.JsonObject): com.agani.syncup.chat.ChatSentDto

    @POST("chat/inbox/{id}/typing")
    suspend fun chatInboxTyping(@Header("Authorization") auth: String, @Path("id") id: Long): com.google.gson.JsonObject

    @POST("chat/inbox/{id}/clear")
    suspend fun chatClear(@Header("Authorization") auth: String, @Path("id") id: Long): com.google.gson.JsonObject

    @POST("chat/inbox/{id}/image")
    suspend fun chatInboxImage(@Header("Authorization") auth: String, @Path("id") id: Long): com.agani.syncup.chat.ChatUploadDto

    // ---- Pesu, anonymous chat (pesu/Pesu.kt). Signed in: the Bearer token; signed out: the phone's Pesu key.
    // A null header is left out.
    @GET("pesu/me")
    suspend fun pesuMe(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?): com.agani.syncup.pesu.PesuMeResponse

    @POST("pesu/me")
    suspend fun pesuSave(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.PesuMeResponse

    @POST("pesu/start")
    suspend fun pesuStart(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.PesuStartResponse

    @POST("pesu/me/delete")
    suspend fun pesuDelete(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?): com.google.gson.JsonObject

    @POST("pesu/media")
    suspend fun pesuMedia(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.agani.syncup.chat.ChatUploadDto

    @GET("pesu/chats")
    suspend fun pesuChats(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?): com.agani.syncup.pesu.PesuChatsResponse

    @POST("pesu/chats/start")
    suspend fun pesuStartChat(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.PesuChatResponse

    @POST("pesu/find")
    suspend fun pesuFind(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.PesuChatResponse

    @GET("pesu/chats/{id}")
    suspend fun pesuThread(
        @Header("Authorization") auth: String?,
        @Header("X-Pesu-Key") key: String?,
        @Path("id") id: Long,
        @Query("after") after: Long? = null,
        @Query("before") before: Long? = null,
        /** Jump to a message (a quote, a search result): 20 before it up to the newest. */
        @Query("from_id") fromId: Long? = null,
        /** How many (the server's page size when null). A notification asks for its last few with a huge [before]:
         *  only the newest page *without* [before] marks the chat read. */
        @Query("limit") limit: Int? = null,
    ): com.agani.syncup.pesu.PesuThreadResponse

    /** Forward one message to up to 5 chats / group chats: {from: {chat|group: id}, message, to: [{chat|group: id}]}. */
    @POST("pesu/forward")
    suspend fun pesuForward(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** Search across Talk: chats, group chats and messages. */
    @GET("pesu/search")
    suspend fun pesuSearch(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Query("q") q: String,
                           @Query("locked") locked: String? = null): com.agani.syncup.pesu.PesuSearchResponse

    /** Search inside one chat: the ids of its messages that match (newest first). */
    @GET("pesu/chats/{id}/search")
    suspend fun pesuChatSearch(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("id") id: Long, @Query("q") q: String): com.google.gson.JsonObject

    /** Battery sharing (pesu/TalkBattery.kt): {level, charging} — kept only while my sharing is on. */
    @POST("pesu/battery")
    suspend fun pesuBattery(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** Talk on the web (pesu/TalkWeb.kt): this phone links browsers — scan / type a code, Approve, list, log out. */
    @POST("pesu/web/find")
    suspend fun pesuWebFind(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.TalkWebLinkResponse

    @POST("pesu/web/{id}/answer")
    suspend fun pesuWebAnswer(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("id") id: Long, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.TalkWebLinkResponse

    @GET("pesu/web/links")
    suspend fun pesuWebLinks(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?): com.agani.syncup.pesu.TalkWebLinksResponse

    @POST("pesu/web/logout")
    suspend fun pesuWebLogoutAll(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    @POST("pesu/web/{id}/logout")
    suspend fun pesuWebLogout(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("id") id: Long, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    @POST("pesu/web/settings")
    suspend fun pesuWebSettings(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    @POST("pesu/chats/{id}/send")
    suspend fun pesuSend(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("id") id: Long, @Body body: com.google.gson.JsonObject): com.agani.syncup.pesu.PesuSentResponse

    /** accept · decline · hide · report */
    @POST("pesu/chats/{id}/{what}")
    suspend fun pesuChatAction(
        @Header("Authorization") auth: String?,
        @Header("X-Pesu-Key") key: String?,
        @Path("id") id: Long,
        @Path("what") what: String,
        @Body body: com.google.gson.JsonObject,
    ): com.google.gson.JsonObject

    /** Locked chats (pesu/TalkLock): pin · check · reset */
    @POST("pesu/lock/{what}")
    suspend fun pesuLock(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("what") what: String, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** block · unblock */
    @POST("pesu/{what}")
    suspend fun pesuBlock(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @Path("what") what: String, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    /** Calls (calls/Calls.kt): pesu/chats/<id>/call, pesu/calls/now, pesu/calls/<token>[/answer|decline|…]; with SyncUp
     *  Support: chat/call, chat/inbox/<account>/call, chat/calls/… */
    @GET
    suspend fun callGet(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @retrofit2.http.Url url: String): com.agani.syncup.calls.CallAnswerDto

    @POST
    suspend fun callPost(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?, @retrofit2.http.Url url: String,
                         @Body body: com.google.gson.JsonObject): com.agani.syncup.calls.CallAnswerDto

    // ---- Share across the internet (devices/Drops.kt): a file by code. Bearer and/or this install's id + secret.
    @POST("drops/sign")
    suspend fun dropSign(
        @Header("Authorization") auth: String?, @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?, @Body body: com.google.gson.JsonObject,
    ): com.agani.syncup.chat.ChatUploadDto

    @POST("drops")
    suspend fun dropCreate(
        @Header("Authorization") auth: String?, @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?, @Body body: com.google.gson.JsonObject,
    ): com.agani.syncup.devices.DropDto

    @GET("drops/{code}")
    suspend fun dropFetch(
        @Header("Authorization") auth: String?, @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?, @Path("code") code: String,
    ): com.agani.syncup.devices.DropDto

    /** SyncUp Live: a ticket for the relay. Each header that's there adds its rooms; a null one is left out. */
    @GET("live/ticket")
    suspend fun liveTicket(
        @Header("Authorization") auth: String?,
        @Header("X-Pesu-Key") key: String?,
        @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?,
    ): com.agani.syncup.live.LiveTicketDto

    @GET("pesu/blocked")
    suspend fun pesuBlocked(@Header("Authorization") auth: String?, @Header("X-Pesu-Key") key: String?): com.agani.syncup.pesu.PesuBlockedResponse

    // Notifications page. Signed in: the Bearer token. Signed out: this phone's id + secret (from
    // device/hello) instead — a null header is left out.
    @GET("notifications")
    suspend fun notifications(
        @Header("Authorization") auth: String?,
        @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?,
        @Query("tab") tab: String,
        @Query("before") before: String?,
        @Query("limit") limit: Int = 30,
    ): NotificationsResponse

    @POST("notifications/read")
    suspend fun readNotifications(
        @Header("Authorization") auth: String?,
        @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?,
        @Body body: NotificationsReadRequest,
    ): NotificationsCountResponse

    @GET("notifications/count")
    suspend fun notificationsCount(
        @Header("Authorization") auth: String?,
        @Header("X-Device-Id") deviceId: String?,
        @Header("X-Device-Secret") deviceSecret: String?,
    ): NotificationsCountResponse

    // ---- Tools → Cloudinary (the server only signs; the phone talks to Cloudinary itself) ----
    @GET("cloud/access")
    suspend fun cloudAccess(@Header("Authorization") auth: String): com.agani.syncup.cloud.CloudAccess

    /** Everything accounts only: the API key for Cloudinary's full API on this phone (kept in memory). */
    @POST("cloud/credentials")
    suspend fun cloudCredentials(@Header("Authorization") auth: String): com.agani.syncup.cloud.CloudCreds

    @GET("cloud/files")
    suspend fun cloudFiles(
        @Header("Authorization") auth: String,
        @Query("folder") folder: String? = null,
        @Query("path") path: String? = null,
    ): com.agani.syncup.cloud.CloudListingDto

    /** A signed link to read the person's own folder straight from Cloudinary, and the files the server knows. */
    @GET("cloud/look")
    suspend fun cloudLook(@Header("Authorization") auth: String): com.agani.syncup.cloud.CloudLook

    @POST("cloud/sign")
    suspend fun cloudSign(
        @Header("Authorization") auth: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): com.agani.syncup.cloud.SignedRequest

    @POST("cloud/uploaded")
    suspend fun cloudUploaded(@Header("Authorization") auth: String, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject

    @POST("cloud/deleted")
    suspend fun cloudDeleted(@Header("Authorization") auth: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): com.google.gson.JsonObject

    @POST("cloud/renamed")
    suspend fun cloudRenamed(@Header("Authorization") auth: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): com.google.gson.JsonObject

    @POST("cloud/folders")
    suspend fun cloudFolderCreate(@Header("Authorization") auth: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): com.google.gson.JsonObject

    @POST("cloud/folders/delete")
    suspend fun cloudFolderDelete(@Header("Authorization") auth: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): com.google.gson.JsonObject

    @GET("cloud/accounts")
    suspend fun cloudAccounts(@Header("Authorization") auth: String): com.agani.syncup.cloud.CloudPeople

    @GET("cloud/pending")
    suspend fun cloudPending(@Header("Authorization") auth: String): com.agani.syncup.cloud.CloudPending

    /** The Storage details: the person's own folder by kind and file type, and the shared plan. */
    @GET("cloud/stats")
    suspend fun cloudStats(@Header("Authorization") auth: String): com.agani.syncup.cloud.CloudStats

    /** Everything accounts pass on Cloudinary's usage report, so everyone sees the plan's use. */
    @POST("cloud/usage")
    suspend fun cloudUsage(@Header("Authorization") auth: String, @Body body: com.google.gson.JsonObject): com.google.gson.JsonObject
}
