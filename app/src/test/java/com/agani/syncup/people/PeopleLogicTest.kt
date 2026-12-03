package com.agani.syncup.people

import com.agani.syncup.data.SyncChange
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** People's phone-side logic: shared lists' ids ("s<id>:") both ways, Call · Message · WhatsApp numbers, ₹ text. */
class PeopleLogicTest {
    private fun task(list: String) = JsonObject().apply { addProperty("title", "Pay fees"); addProperty("list", list) }

    @Test
    fun someoneElsesListGetsItsOwnIdsOnThisPhone() {
        val local = Spaces.toLocal(12, SyncChange("task", "t1", task("personal"), 5, false))
        assertEquals("s12:t1", local.key)
        assertEquals("s12:personal", local.data!!.get("list").asString)
        assertEquals(12L, Spaces.spaceOf(local.key))
        assertEquals("t1", Spaces.strip(local.key))
    }

    @Test
    fun goingUpTheyTurnBackIntoTheServersIdsWithTheirSpace() {
        val up = Spaces.toServer(SyncChange("task", "s12:t1", task("s12:personal"), 5, false))
        assertEquals("t1", up.key)
        assertEquals("personal", up.data!!.get("list").asString)
        assertEquals(12L, up.space)
        // My own things go up as they are (the server finds my own shared lists by their list).
        val mine = Spaces.toServer(SyncChange("task", "t2", task("personal"), 5, false))
        assertEquals("t2", mine.key)
        assertNull(mine.space)
        assertNull(Spaces.spaceOf("personal"))
        assertNull(Spaces.spaceOf("s:x"))
    }

    @Test
    fun numbersTypedOrPickedBecomeDialable() {
        assertEquals("+919876543210", ContactActions.normalize("98765 43210"))
        assertEquals("+919876543210", ContactActions.normalize("098765-43210"))
        assertEquals("+919876543210", ContactActions.normalize("+91 98765 43210"))
        assertEquals("+919876543210", ContactActions.normalize("919876543210"))
        assertEquals("+447700900123", ContactActions.normalize("+44 7700 900123"))
        assertNull(ContactActions.normalize("123"))
        assertEquals("+91 98765 43210", ContactActions.shown("+919876543210"))
    }

    @Test
    fun rupeesReadLikeIndia() {
        assertEquals("₹1,380", rupees(138000))
        assertEquals("₹1,00,000", rupees(10_000_000))
        assertEquals("₹5.50", rupees(550))
    }
}
