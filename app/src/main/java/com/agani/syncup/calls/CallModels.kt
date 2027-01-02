package com.agani.syncup.calls

import com.agani.syncup.pesu.PesuPersonDto
import com.google.gson.annotations.SerializedName

/** One side's view of a call (AG-PROJ01 mobileapi/talk_calls.py and support_calls.py call_dict). [id] is its secret token;
 *  [direct]: the two are connected in People (or it's a support call), so they may connect straight to each other. */
data class CallDto(
    val id: String = "",
    /** A call in the chat with admin: from a person to SyncUp Support, or the other way round. */
    val support: Boolean = false,
    /** Support's side of a support call: who of the team has it. */
    val by: String = "",
    /** The Talk chat; for a support call the person's account on support's side, 0 on the person's. */
    val chat: Long = 0,
    val video: Boolean = false,
    /** ringing · answered · declined · missed · cancelled · ended · busy */
    val state: String = "",
    val mine: Boolean = false,
    val peer: PesuPersonDto = PesuPersonDto(),
    val direct: Boolean = false,
    /** I locked this chat (TalkLock): ringing doesn't say who it is. */
    val locked: Boolean = false,
    val room: String = "",
    @SerializedName("caller_client") val callerClient: String = "",
    @SerializedName("callee_client") val calleeClient: String = "",
    @SerializedName("age_ms") val ageMs: Long = 0,
    @SerializedName("ring_ms") val ringMs: Long = 45_000,
    @SerializedName("talked_ms") val talkedMs: Long = 0,
) {
    val over: Boolean get() = state in OVER

    companion object { val OVER = setOf("declined", "missed", "cancelled", "ended", "busy") }
}

/** SyncUp Support as the other side of a call (the server's word for it). */
internal const val SUPPORT_CODE = "support"

/** Where a call comes from, said next to [name] (the call screen, its notification) — unless that's the same words. */
internal fun callFrom(support: Boolean, name: String): String? = (if (support) "SyncUp Support" else "Talk").takeIf { it != name }

data class CallAnswerDto(val call: CallDto? = null)

/** May I call the person in this chat? [why]: the reason, in the server's words, when not. */
data class CanCallDto(val ok: Boolean = false, val why: String = "", val direct: Boolean = false)

/**
 * A finished call in a chat: an ordinary message from the caller ("📞 Voice call · 3:12", "🎥 Video call · No answer"),
 * which this app and Talk in the browser show as a card; older apps show the words.
 */
object CallLine {
    private val LINE = Regex("""^(📞 Voice|🎥 Video) call · (No answer|Declined|Busy|\d{1,3}(?::\d\d){1,2})$""")

    data class Sent(val video: Boolean, val how: String) {
        /** They talked; otherwise nobody answered (or it was declined). */
        val talked: Boolean get() = how.first().isDigit()
        /** For the person who was called: a call they missed. */
        fun missed(mine: Boolean) = !talked && !mine && how != "Declined"
    }

    fun parse(text: String?): Sent? {
        val m = LINE.find(text?.trim() ?: return null) ?: return null
        return Sent(m.groupValues[1] != "📞 Voice", m.groupValues[2])
    }

    /** "Voice call" · "Missed video call". */
    fun title(c: Sent, mine: Boolean): String =
        if (c.missed(mine)) (if (c.video) "Missed video call" else "Missed voice call") else if (c.video) "Video call" else "Voice call"

    /** The message as one line for a list, a quote or a notification; any other message as it is. */
    fun line(text: String, mine: Boolean): String {
        val c = parse(text) ?: return text
        return (if (c.video) "🎥 " else "📞 ") + title(c, mine) + (if (c.missed(mine)) "" else " · ${c.how}")
    }
}

/** 3:12, 1:02:03. */
internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
