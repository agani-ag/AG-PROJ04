package com.agani.syncup.pesu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A battery sent in a chat: an ordinary message this app shows as a card. */
class BatteryMessageTest {
    @Test fun `what is sent is read back`() {
        for (level in listOf(0, 7, 76, 100)) for (charging in listOf(true, false)) for (yours in listOf(true, false)) for (words in listOf("", "Low! Call me\nbefore 6"))
            assertEquals(BatteryMessage.Sent(level, charging, words, yours), BatteryMessage.parse(BatteryMessage.text(level, charging, words, yours)))
    }

    @Test fun `an older app shows a readable line`() {
        assertEquals("🔋 Battery 76% · Charging", BatteryMessage.text(76, true))
        assertEquals("🔋 Battery 9%\n\nsoon off", BatteryMessage.text(9, false, " soon off "))
        assertEquals("🔋 Your battery 9%\n\nPlease charge it.", BatteryMessage.text(9, false, "Please charge it.", yours = true))
    }

    @Test fun `other messages stay words`() {
        for (t in listOf(null, "", "🔋", "Battery 76%", "🔋 Battery 101%", "🔋 Battery 76% left", "🔋 Your battery", "🔋 My battery 76%", "my 🔋 Battery 76%", "🔋 Battery 76%\nnext line"))
            assertNull(t, BatteryMessage.parse(t))
    }

    @Test fun `each side reads whose battery it is`() {
        val mine = BatteryMessage.Sent(50, false, ""); val theirs = mine.copy(yours = true)
        assertEquals("My battery", BatteryMessage.title(mine, mine = true, name = "Ann"))
        assertEquals("Ann's battery", BatteryMessage.title(mine, mine = false, name = "Ann"))
        assertEquals("Ann's battery", BatteryMessage.title(theirs, mine = true, name = "Ann"))
        assertEquals("Your battery", BatteryMessage.title(theirs, mine = false, name = "Ann"))
        assertEquals("Their battery", BatteryMessage.title(mine, mine = false, name = null))
    }

    @Test fun `in a list, their battery sent by me doesn't read as mine`() {
        val t = BatteryMessage.text(9, false, "Please charge it.", yours = true)
        assertEquals("🔋 Their battery 9%\n\nPlease charge it.", BatteryMessage.line(t, mine = true))
        assertEquals(t, BatteryMessage.line(t, mine = false))
        for (other in listOf("🔋 Battery 9%", "🔋 Your battery is old", "hello")) assertEquals(other, BatteryMessage.line(other, mine = true))
    }

    @Test fun `ready words fit the level`() {
        for (level in 0..100) for (charging in listOf(true, false)) for (yours in listOf(true, false)) {
            val w = BatteryMessage.words(level, charging, yours)
            assertTrue("$level $charging $yours", w.isNotEmpty() && w.none { it.isBlank() } && w.toSet().size == w.size)
            if (!charging) assertEquals("$level", level <= 30, if (yours) "Please charge it" in w[0] else "I need to charge" in w[0])
        }
    }
}
