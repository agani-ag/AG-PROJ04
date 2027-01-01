package com.agani.syncup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A letter or number a code can have, as it's kept (capital), or null. */
private fun codeChar(c: Char, digits: Boolean): Char? = when (c) {
    in '0'..'9' -> c
    in 'A'..'Z' -> c.takeUnless { digits }
    in 'a'..'z' -> if (digits) null else c - 32
    else -> null
}

/**
 * The whole code in a pasted [text], else null: "SYNC-GZ2-CQH", "gz2cqh", or a message or link that has it
 * ("Connect with me on SyncUp: SYNC-XS7Q-YZSC …").
 */
internal fun codeInText(text: String, length: Int, digits: Boolean = false): String? {
    val all = text.mapNotNull { codeChar(it, digits) }.joinToString("")
    if (digits) return all.takeIf { it.length == length }
    val half = "([A-Z0-9]{${length / 2}})"
    Regex("SYNC-$half-?$half(?![A-Z0-9])", RegexOption.IGNORE_CASE).find(text)?.let { return (it.groupValues[1] + it.groupValues[2]).uppercase() }
    Regex("(?:/go/[a-z]+/|syncup://[a-z]+/)([A-Z0-9]{$length})(?![A-Z0-9])", RegexOption.IGNORE_CASE).find(text)?.let { return it.groupValues[1].uppercase() }
    return (if (all.length == length + 4) all.removePrefix("SYNC") else all).takeIf { it.length == length }
}

/**
 * What the boxes hold once the keyboard made [new] (its cursor at [cursor]) out of [old], and where the next letter goes.
 * A pasted code fills every box; when they're all full, a letter takes the place of the one in its box.
 */
internal fun codeTyped(old: String, new: String, cursor: Int, length: Int, digits: Boolean = false): Pair<String, Int> {
    val before = old.commonPrefixWith(new).length
    val after = old.drop(before).commonSuffixWith(new.drop(before)).length
    val put = new.substring(before, new.length - after)
    if (put.length > 1) codeInText(put, length, digits)?.let { return it to length }
    val clean = new.mapNotNull { codeChar(it, digits) }.joinToString("")
    val at = new.take(cursor).count { codeChar(it, digits) != null }
    // "SYNC" typed out of habit: it's already there.
    if (!digits && clean == "SYNC" && old.uppercase() == "SYN") return "" to 0
    val over = (clean.length - length).coerceAtLeast(0)
    val text = (clean.take(at) + clean.drop(at + over)).take(length)
    return text to at.coerceAtMost(text.length)
}

/** Holding a box shows its own "Paste"; Android's cut / copy / paste strip stays away (it can't see the boxes, and lands beside them). */
private object NoToolbar : TextToolbar {
    override val status = TextToolbarStatus.Hidden
    override fun hide() = Unit
    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) = Unit
}

/** S Y N C, each in its own box, in a row of its own above a code: only to read (user, 1 Jan 2027). */
@Composable
fun SyncBoxes(modifier: Modifier = Modifier) {
    Row(modifier.clearAndSetSemantics { contentDescription = "SYNC" }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        "SYNC".forEach { ReadBox(it, 28.dp, 36.dp, 15, MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** This phone's own code to read out or type somewhere else, in boxes like the ones it's typed into. */
@Composable
fun CodeShown(code: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SyncBoxes()
        Row(Modifier.clearAndSetSemantics { contentDescription = code.toList().joinToString(" ") }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            code.forEachIndexed { i, c ->
                if (i == code.length / 2) Spacer(Modifier.width(5.dp))
                ReadBox(c, 36.dp, 46.dp, 21, MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun ReadBox(c: Char, width: Dp, height: Dp, text: Int, color: Color) {
    Box(Modifier.size(width, height).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val size = with(LocalDensity.current) { (text * fontScale.coerceAtMost(1.15f)).dp.toSp() }
        Text(c.toString(), fontSize = size, lineHeight = size, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, color = color)
    }
}

/**
 * A code typed letter by letter: one box for each (user, 1 Jan 2027), everywhere a SYNC code is asked for. "SYNC" itself
 * isn't typed — only the main search needs it, to know it's a code. A tap on a box puts that letter right; holding
 * a box pastes (the whole code, or a message or link with it). [digits]: numbers only, for a code from a website.
 */
@Composable
fun CodeInput(
    value: String, onValueChange: (String) -> Unit, length: Int, modifier: Modifier = Modifier,
    digits: Boolean = false, error: String? = null, autoFocus: Boolean = false, onDone: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    var kept by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // [kept] stays just as the keyboard typed it (small letters too; the boxes show capitals): changing it under the
    // keyboard makes the keyboard start over, and a fast typist loses letters. Filled from outside (a scanned QR): the cursor after it.
    val field = if (kept.text.uppercase() == value) kept else TextFieldValue(value, TextRange(value.length))
    val now by rememberUpdatedState(field)
    fun take(new: TextFieldValue) {
        val old = now.text
        if (new.text == old) { kept = new; return }
        val (text, at) = codeTyped(old, new.text, new.selection.end, length, digits)
        kept = if (text == new.text.uppercase() && at == new.selection.end) new else TextFieldValue(text, TextRange(at))
        if (text != old.uppercase()) onValueChange(text)
    }
    LaunchedEffect(Unit) { if (autoFocus) runCatching { focus.requestFocus() } }

    Column(modifier) {
        if (!digits) SyncBoxes(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp))
        CompositionLocalProvider(LocalTextToolbar provides NoToolbar) { BasicTextField(
            value = field, onValueChange = ::take, singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
                keyboardType = if (digits) KeyboardType.Number else KeyboardType.Ascii, imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { if (now.text.length == length) onDone() }),
            cursorBrush = SolidColor(Color.Transparent),
            modifier = Modifier.align(if (digits) Alignment.Start else Alignment.CenterHorizontally).widthIn(max = (length * 66).dp).fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = if (digits) "The code, $length numbers" else "The code, $length letters and numbers, without SYNC" },
            decorationBox = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (length > 6) 4.dp else 6.dp)) {
                    repeat(length) { i ->
                        // The two halves apart, as the code is shown.
                        if (!digits && i == length / 2) Box(Modifier.width(7.dp).height(2.dp).background(cs.onSurfaceVariant))
                        val active = focused && field.selection.start == i
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerLowest)
                                .border(if (active) 2.dp else 1.dp, if (error != null) cs.error else if (active) cs.primary else cs.outline.copy(alpha = .5f), RoundedCornerShape(12.dp))
                                .pointerInput(i) {
                                    detectTapGestures(onLongPress = { held = true }, onTap = {
                                        val text = now.text
                                        kept = TextFieldValue(text, if (i < text.length) TextRange(i, i + 1) else TextRange(text.length))
                                        focus.requestFocus()
                                        keyboard?.show()
                                    })
                                },
                        ) {
                            // Very large text settings: no bigger than its box.
                            val size = with(LocalDensity.current) { (20 * fontScale.coerceAtMost(1.25f)).dp.toSp() }
                            field.text.getOrNull(i)?.let { Text(it.uppercase(), fontSize = size, lineHeight = size, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, color = cs.onSurface) }
                        }
                    }
                }
                DropdownMenu(expanded = held, onDismissRequest = { held = false }) {
                    DropdownMenuItem(text = { Text("Paste") }, onClick = {
                        held = false
                        val pasted = clipboard.getText()?.text.orEmpty()
                        // A whole code fills the boxes; anything else goes in where the cursor is.
                        codeInText(pasted, length, digits)?.let { take(TextFieldValue(it, TextRange(length))) }
                            ?: now.let { f ->
                                val put = pasted.take(40)
                                take(TextFieldValue(f.text.replaceRange(f.selection.min, f.selection.max, put), TextRange(f.selection.min + put.length)))
                            }
                    })
                }
            },
        ) }
        if (error != null) Text(error, color = cs.error, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
}
