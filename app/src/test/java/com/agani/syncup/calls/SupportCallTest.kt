package com.agani.syncup.calls

import com.agani.syncup.chat.ChatThreadDto
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calls with SyncUp Support, as the server sends them (AG-PROJ01 mobileapi/support_calls.py call_dict, for_thread). */
class SupportCallTest {
    private fun call(json: String) = Gson().fromJson(json, CallDto::class.java)

    @Test fun thePersonSeesSyncUpSupport() {
        val c = call("""{"id": "tok", "support": true, "chat": 0, "video": true, "state": "ringing", "mine": false,
            "peer": {"code": "support", "shown": "SyncUp Support", "name": "SyncUp Support", "gone": false, "last_seen_ms": 0},
            "direct": true, "locked": false, "room": "room:call-tok", "caller_client": "a", "callee_client": "", "age_ms": 5,
            "ring_ms": 45000, "talked_ms": 0, "by": ""}""")
        assertTrue(c.support && c.direct && c.video)
        assertEquals(0L, c.chat)
        assertEquals(SUPPORT_CODE, c.peer.code)
        assertEquals("SyncUp Support", c.peer.label)
        assertFalse(c.over)
    }

    @Test fun supportSeesWhoItIsAndWhoHasIt() {
        val c = call("""{"id": "tok", "support": true, "chat": 12, "state": "answered", "mine": false,
            "peer": {"code": "acct12", "shown": "asha@example.org", "name": "Asha"}, "by": "Priya"}""")
        assertEquals(12L, c.chat)
        assertEquals("Asha", c.peer.label)
        assertEquals("Priya", c.by)
    }

    @Test fun aTalkCallIsNotASupportCall() {
        val c = call("""{"id": "tok", "chat": 3, "state": "ringing", "peer": {"code": "XS7QYZSC"}}""")
        assertFalse(c.support)
        assertEquals("", c.by)
    }

    @Test fun aRingingCallSaysWhereItsFrom() {
        assertEquals("SyncUp Support", callFrom(support = true, name = "Asha"))  // a person calls support: an agent sees both
        assertNull(callFrom(support = true, name = "SyncUp Support"))  // support calls a person: the name says it
        assertEquals("Talk", callFrom(support = false, name = "Asha"))
        assertNull(callFrom(support = false, name = "Talk"))  // a locked chat: only "Talk", not who
    }

    @Test fun theChatSaysWhetherICanCall() {
        val none = Gson().fromJson("""{"messages": [], "images": false}""", ChatThreadDto::class.java)
        assertNull(none.calls)  // an older server, or calls with support are off
        val no = Gson().fromJson("""{"messages": [], "calls": {"ok": false, "why": "Chat is switched off right now.", "direct": true}}""", ChatThreadDto::class.java)
        assertFalse(no.calls!!.ok)
        assertEquals("Chat is switched off right now.", no.calls!!.why)
    }
}
