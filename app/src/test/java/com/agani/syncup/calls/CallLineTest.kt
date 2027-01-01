package com.agani.syncup.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line a finished call leaves in a chat (written by the server: mobileapi/talk_calls.py log_text). */
class CallLineTest {
    @Test fun readsTheServersLines() {
        assertEquals(CallLine.Sent(false, "3:12"), CallLine.parse("📞 Voice call · 3:12"))
        assertEquals(CallLine.Sent(true, "1:02:03"), CallLine.parse("🎥 Video call · 1:02:03"))
        assertEquals(CallLine.Sent(false, "No answer"), CallLine.parse("📞 Voice call · No answer"))
        assertTrue(CallLine.parse("🎥 Video call · 0:07")!!.talked)
        assertFalse(CallLine.parse("📞 Voice call · Busy")!!.talked)
    }

    @Test fun leavesOtherMessagesAlone() {
        listOf("Voice call · 3:12", "📞 Voice call", "📞 Voice call · 3:12 and more", "hello", "", null, "📞 Voice call · soon").forEach { assertNull(it, CallLine.parse(it)) }
        assertEquals("hello", CallLine.line("hello", true))
    }

    @Test fun whoMissedIt() {
        assertEquals("📞 Voice call · No answer", CallLine.line("📞 Voice call · No answer", mine = true))
        assertEquals("📞 Missed voice call", CallLine.line("📞 Voice call · No answer", mine = false))
        assertEquals("🎥 Missed video call", CallLine.line("🎥 Video call · Busy", mine = false))
        // I declined it myself: that isn't missed.
        assertEquals("📞 Voice call · Declined", CallLine.line("📞 Voice call · Declined", mine = false))
        assertEquals("🎥 Video call · 12:00", CallLine.line("🎥 Video call · 12:00", mine = false))
    }

    @Test fun clockWords() {
        assertEquals("0:00", clock(-5))
        assertEquals("3:12", clock(192_900))
        assertEquals("1:02:03", clock(3_723_000))
    }
}
