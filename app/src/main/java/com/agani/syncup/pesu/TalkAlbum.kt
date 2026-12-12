package com.agani.syncup.pesu

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.agani.syncup.chat.GalleryPicture
import com.agani.syncup.ui.chatDay
import com.agani.syncup.ui.chatTime

/**
 * Photo albums in Talk (user, 12 Dec 2026: "like WhatsApp, multiple images grouped in one message"). Photos one person
 * sends one after another (within a minute) show as one bubble: 2 side by side, 3 as one big and two small, 4 or more
 * as a 2 × 2 grid with "+N" on the last. Only the first may carry words — they show under the grid. Each photo is
 * still its own message: tap opens it (swipe through the chat's photos), hold opens that photo's menu.
 */
private const val ALBUM_GAP_MS = 60_000L

private fun albumable(m: PesuMessageDto?): Boolean {
    val md = m?.media ?: return false
    return md.kind == "image" && !md.gif && md.url.isNotBlank() && m.reply == null && !m.blocked
}

/**
 * The albums in [messages] (oldest first; null = a message still sending): for each index, the index of its album's
 * newest photo (where the album is drawn), or -1. [sender]: who sent the message at an index.
 */
internal fun albumPlan(messages: List<PesuMessageDto?>, sender: (Int) -> String): IntArray {
    val head = IntArray(messages.size) { -1 }
    var start = 0
    for (i in 0..messages.size) {
        val joins = i < messages.size && i > start && albumable(messages[i]) && albumable(messages[i - 1]) &&
            sender(i) == sender(i - 1) && messages[i]!!.atMs - messages[i - 1]!!.atMs <= ALBUM_GAP_MS && messages[i]!!.text.isBlank()
        if (!joins) {
            // close the run start until i - 1
            val end = i - 1
            if (end - start >= 1 && albumable(messages.getOrNull(start))) for (k in start..end) head[k] = end
            start = i
        }
    }
    return head
}

/** The album's photos in a bubble. [width]: as wide as a single photo. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TalkAlbum(items: List<PesuMessageDto>, onOpen: (PesuMessageDto) -> Unit, onLongPress: (PesuMessageDto) -> Unit, width: Dp = 240.dp) {
    val gap = 3.dp
    val half = (width - gap) / 2
    @Composable
    fun Tile(m: PesuMessageDto, w: Dp, h: Dp, more: Int = 0) {
        Box(Modifier.size(w, h).combinedClickable(onClickLabel = "Open", onLongClickLabel = "Message options",
            onLongClick = { onLongPress(m) }, onClick = { onOpen(m) })) {
            AsyncImage(model = cloudSized(m.media!!.url, 400), contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (more > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.Center) {
                Text("+$more", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        when (items.size) {
            2 -> Row(horizontalArrangement = Arrangement.spacedBy(gap)) { Tile(items[0], half, half); Tile(items[1], half, half) }
            3 -> {
                Tile(items[0], width, width * 0.62f)
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) { Tile(items[1], half, half); Tile(items[2], half, half) }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) { Tile(items[0], half, half); Tile(items[1], half, half) }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) { Tile(items[2], half, half); Tile(items[3], half, half, more = items.size - 4) }
            }
        }
    }
}

/**
 * Every picture in the chat (oldest first) for the full-screen viewer, so it swipes left and right through them all
 * (user, 12 Dec 2026). Photos and GIFs; videos open in the player. [who]: the sender's name for a message.
 */
internal fun talkGallery(messages: List<PesuMessageDto>, who: (PesuMessageDto) -> String): List<Pair<PesuMessageDto, GalleryPicture>> =
    messages.mapNotNull { m ->
        val md = m.media?.takeIf { it.url.isNotBlank() } ?: return@mapNotNull null
        if (m.blocked || !(md.kind == "image" || md.gif)) return@mapNotNull null
        val video = md.gif && md.kind == "video"
        val url = if (video && md.url.contains("/video/upload/") && md.url.endsWith(".gif")) md.url.dropLast(4) + ".mp4" else md.url
        val ratio = if ((md.width ?: 0) > 0 && (md.height ?: 0) > 0) md.width!!.toFloat() / md.height!! else 1f
        m to GalleryPicture(url, gif = md.gif, video = video, ratio = ratio, title = who(m), subtitle = chatDay(m.atMs) + ", " + chatTime(m.atMs))
    }

/** The album's reactions together: each emoji once, with everyone who put it on any of its photos. */
internal fun albumReactions(album: List<PesuMessageDto>, myCode: String): List<com.agani.syncup.ui.ReactionChip> =
    album.flatMap { it.reactions.orEmpty() }.groupBy { it.emoji }.map { (emoji, rs) ->
        val who = rs.flatMap { it.who }.toSet()
        com.agani.syncup.ui.ReactionChip(emoji, who.size, myCode in who)
    }
