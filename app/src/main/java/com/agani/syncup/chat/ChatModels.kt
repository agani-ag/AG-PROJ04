package com.agani.syncup.chat

import com.google.gson.annotations.SerializedName

/** A picture with a message (Cloudinary). */
data class ChatImageDto(val url: String = "", val width: Int? = null, val height: Int? = null)

/** One message. sender: "user" (the person) or "admin" (support). by: the agent who replied (agents only). */
data class ChatMessageDto(
    val id: Long = 0,
    val sender: String = "user",
    val body: String = "",
    @SerializedName("created_at_ms") val createdAtMs: Long = 0,
    val image: ChatImageDto? = null,
    val by: String? = null,
    /** Its words were changed after sending. */
    val edited: Boolean = false,
)

/** Who a support agent is chatting with, and whether SyncUp is open on their phone. */
data class ChatPersonDto(
    val id: Long = 0,
    val name: String = "",
    val email: String = "",
    val online: Boolean = false,
    @SerializedName("last_seen_ms") val lastSeenMs: Long = 0,
)

/** GET chat/thread (the person) or chat/inbox/<id> (an agent): a page of messages and the live bits. */
data class ChatThreadDto(
    val messages: List<ChatMessageDto> = emptyList(),
    @SerializedName("has_more") val hasMore: Boolean = false,
    @SerializedName("read_upto_id") val readUptoId: Long = 0,
    @SerializedName("admin_typing") val adminTyping: Boolean = false,
    @SerializedName("admin_online") val adminOnline: Boolean = false,
    @SerializedName("user_typing") val userTyping: Boolean = false,
    val images: Boolean = false,
    val account: ChatPersonDto? = null,
    /** May I call the other side? null: calls with support are off (no buttons). */
    val calls: com.agani.syncup.calls.CanCallDto? = null,
)

data class ChatSentDto(val message: ChatMessageDto? = null)

/** A signed Cloudinary upload for one picture: post [params] and the file to [url]. */
data class ChatUploadDto(
    val url: String = "",
    val params: Map<String, String> = emptyMap(),
    @SerializedName("max_bytes") val maxBytes: Long = 10L * 1024 * 1024,
)

/** One row of an agent's inbox. */
data class ConversationDto(
    val id: Long = 0,
    val name: String = "",
    val email: String = "",
    val unread: Int = 0,
    @SerializedName("last_body") val lastBody: String = "",
    @SerializedName("last_sender") val lastSender: String = "",
    @SerializedName("last_at_ms") val lastAtMs: Long = 0,
    val online: Boolean = false,
    @SerializedName("last_seen_ms") val lastSeenMs: Long = 0,
)

data class InboxDto(
    val conversations: List<ConversationDto> = emptyList(),
    val active: Int = 0,
    val images: Boolean = false,
)

/** The agent's + list: people signed in to the app (Active now first). */
data class PeopleDto(val total: Int = 0, val active: Int = 0, val people: List<ChatPersonDto> = emptyList())
