package com.agani.syncup.people

import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName

/** GET people/state — everything Settings → People shows (people.py state_for). */
data class PeopleStateDto(
    val me: PeopleMeDto? = null,
    val limits: PeopleLimitsDto? = null,
    val connections: List<ConnectionDto>? = null,
    val groups: List<GroupDto>? = null,
    val requests: RequestsDto? = null,
    val spaces: List<SpaceDto>? = null,
    val assignments: AssignmentsDto? = null,
    val ledgers: List<LedgerSumDto>? = null,
    val names: Map<String, String>? = null,
    /** Someone in a group with me → which of my groups (for "Assign to"). */
    @SerializedName("groups_of") val groupsOf: Map<String, List<Long>>? = null,
    @SerializedName("asks_first_me") val asksFirstMe: List<Long>? = null,
)

data class PeopleMeDto(
    val id: Long = 0,
    val name: String = "",
    /** My connect code (shown SYNC-ABCD-EFGH). */
    val code: String = "",
    @SerializedName("auto_accept") val autoAccept: Boolean = true,
    @SerializedName("ask_first") val askFirst: List<Long>? = null,
    /** I can be in Talk group chats (18+, on Talk). */
    val talk: Boolean = false,
)

data class PeopleLimitsDto(val members: Int = 20, val groups: Int = 30)

data class ConnectionDto(
    val id: Long = 0,
    val account: Long = 0,
    val name: String = "",
    /** My private label for them ("Husband"). */
    val label: String = "",
    @SerializedName("since_ms") val sinceMs: Long = 0,
    val via: String? = null,
    /** A request: the groups we're both in. */
    val groups: List<String>? = null,
)

data class MemberDto(
    val account: Long = 0,
    val name: String = "",
    val owner: Boolean = false,
    val talk: Boolean = false,
    @SerializedName("since_ms") val sinceMs: Long = 0,
)

data class NameDto(val account: Long = 0, val name: String = "")

data class GroupDto(
    val id: Long = 0,
    val name: String = "",
    val icon: String = "home",
    val colour: String = "orange",
    val owner: Long = 0,
    val mine: Boolean = false,
    val members: List<MemberDto>? = null,
    @SerializedName("talk_on") val talkOn: Int = 0,
    /** Only for its Owner: the group's code, and who's invited. */
    val code: String? = null,
    val invited: List<NameDto>? = null,
)

data class InviteGroupDto(val id: Long = 0, val name: String = "", val icon: String = "home", val colour: String = "orange", val members: Int = 0)

data class InviteDto(val id: Long = 0, val group: InviteGroupDto? = null, val by: String = "", val known: List<String>? = null)

data class AskDto(val id: Long = 0, val account: Long = 0, val name: String = "")

data class RequestsDto(
    val connect: List<ConnectionDto>? = null,
    @SerializedName("connect_out") val connectOut: List<ConnectionDto>? = null,
    val invites: List<InviteDto>? = null,
    val asks: List<AskDto>? = null,
    @SerializedName("asks_out") val asksOut: List<Long>? = null,
)

data class ShareDto(val group: Long? = null, val account: Long? = null, val via: Long? = null, val role: String = "view")

data class AudienceDto(val account: Long = 0, val name: String = "", val role: String = "")

data class SpaceDto(
    val id: Long = 0,
    val kind: String = "",
    val list: String = "",
    val name: String = "",
    val owner: Long = 0,
    @SerializedName("owner_name") val ownerName: String = "",
    val mine: Boolean = false,
    val role: String = "",
    val groups: List<Long>? = null,
    /** Mine only: who I share it with, and everyone who sees it with their role. */
    val shares: List<ShareDto>? = null,
    val audience: List<AudienceDto>? = null,
)

data class AssignmentDto(
    val id: Long = 0,
    val by: Long = 0,
    @SerializedName("by_name") val byName: String = "",
    val to: Long = 0,
    @SerializedName("to_name") val toName: String = "",
    val group: Long? = null,
    @SerializedName("group_name") val groupName: String = "",
    @SerializedName("giver_key") val giverKey: String = "",
    val title: String = "",
    val task: JsonObject? = null,
    /** waiting, accepted, declined. */
    val state: String = "",
    val auto: Boolean = false,
    @SerializedName("created_ms") val createdMs: Long = 0,
    @SerializedName("accepted_ms") val acceptedMs: Long = 0,
    @SerializedName("progress_ms") val progressMs: Long = 0,
    @SerializedName("progress_via") val progressVia: String = "",
    @SerializedName("done_ms") val doneMs: Long = 0,
)

data class AssignmentsDto(val given: List<AssignmentDto>? = null, val waiting: List<AssignmentDto>? = null)

data class LedgerSumDto(val group: Long? = null, val connection: Long? = null, val net: Long = 0, val count: Int = 0)

data class BalanceDto(val account: Long = 0, val name: String = "", val paise: Long = 0)

data class ShareLineDto(val id: Long = 0, val name: String = "", val paise: Long = 0)

data class EntryDto(
    val id: Long = 0,
    val kind: String = "expense",
    val title: String = "",
    val paise: Long = 0,
    @SerializedName("paid_by") val paidBy: Long = 0,
    @SerializedName("paid_by_name") val paidByName: String = "",
    val shares: List<ShareLineDto>? = null,
    val by: Long? = null,
    @SerializedName("at_ms") val atMs: Long = 0,
)

/** GET people/ledger — a group's or two connections' Split ledger, from my side. */
data class LedgerDto(
    val group: Long? = null,
    val connection: Long? = null,
    val me: Long = 0,
    val members: List<NameDto>? = null,
    /** Above 0 they owe me; below 0 I owe them. */
    val balances: List<BalanceDto>? = null,
    val net: Long = 0,
    val entries: List<EntryDto>? = null,
)

/** GET people/code/<code> — what a SYNC code is. */
data class CodeDto(
    /** "person", "group" or "" (nothing). */
    val kind: String = "",
    val code: String = "",
    val name: String = "",
    val me: Boolean = false,
    val state: String = "",
    val icon: String = "home",
    val colour: String = "orange",
    val members: Int = 0,
    @SerializedName("owner_name") val ownerName: String = "",
    val member: Boolean = false,
)

data class OwnedGroupDto(val id: Long = 0, val name: String = "", val icon: String = "home", val colour: String = "orange", val members: List<NameDto>? = null)

/** GET people/before-delete. */
data class BeforeDeleteDto(
    val owned: List<OwnedGroupDto>? = null,
    val connections: Int = 0,
    @SerializedName("member_of") val memberOf: List<String>? = null,
)
