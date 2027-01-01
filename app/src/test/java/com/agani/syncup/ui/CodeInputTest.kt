package com.agani.syncup.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The letter boxes for codes (user, 1 Jan 2027): typing, putting a letter right, pasting. */
class CodeInputTest {
    /** Types [keys] one by one, the cursor moving along as it does in the boxes. */
    private fun type(keys: String, length: Int = 6, digits: Boolean = false, start: String = ""): String {
        var text = start
        var at = start.length
        for (k in keys) codeTyped(text, text.take(at) + k + text.drop(at), at + 1, length, digits).let { text = it.first; at = it.second }
        return text
    }

    @Test fun lettersFillTheBoxesOneByOne() {
        assertEquals("GZ2CQH", type("gz2cqh"))
        assertEquals("GZ2CQH", type("GZ2-CQH"))
        assertEquals("XS7QYZSC", type("xs7q yzsc", 8))
        // More than the boxes hold: left out.
        assertEquals("GZ2CQH", type("gz2cqhK7"))
    }

    @Test fun syncTypedOutOfHabitIsNotPartOfTheCode() {
        assertEquals("GZ2CQH", type("SYNC-GZ2-CQH"))
        assertEquals("XS7QYZSC", type("sync xs7q yzsc", 8))
        // A code that only starts alike stays.
        assertEquals("SYN2CQ", type("SYN2CQ"))
    }

    @Test fun aLetterTakesThePlaceOfTheOneInItsBox() {
        // All full, the cursor before the third letter.
        assertEquals("GZ7CQH" to 3, codeTyped("GZ2CQH", "GZ72CQH", 3, 6))
        // The third letter picked and typed over.
        assertEquals("GZ7CQH" to 3, codeTyped("GZ2CQH", "GZ7CQH", 3, 6))
        assertEquals("GZ2CQ" to 5, codeTyped("GZ2CQH", "GZ2CQ", 5, 6))
        // One taken out of the middle, then put back.
        assertEquals("GZCQH" to 2, codeTyped("GZ2CQH", "GZCQH", 2, 6))
        assertEquals("GZ2CQH" to 3, codeTyped("GZCQH", "GZ2CQH", 3, 6))
    }

    @Test fun pastingFillsEveryBox() {
        for (t in listOf("SYNC-GZ2-CQH", "sync gz2 cqh", "GZ2CQH", " GZ2-CQH\n", "https://example.com/go/group/GZ2CQH/",
            "Join my group on SyncUp: SYNC-GZ2-CQH\nhttps://example.com/go/group/GZ2CQH/")) {
            assertEquals(t, "GZ2CQH", codeInText(t, 6))
            assertEquals(t, "GZ2CQH" to 6, codeTyped("", t, t.length, 6))
            // Over a wrong one that fills the boxes.
            assertEquals(t, "GZ2CQH" to 6, codeTyped("ABCDEF", "ABCDEF$t", 6 + t.length, 6))
        }
        assertEquals("XS7QYZSC", codeInText("Connect with me on SyncUp: SYNC-XS7Q-YZSC\nhttps://example.com/go/people/XS7QYZSC/", 8))
        // Not a code of this length.
        assertNull(codeInText("SYNC-XS7Q-YZSC", 6))
        assertNull(codeInText("hello", 6))
    }

    @Test fun numbersOnlyForACodeFromAWebsite() {
        assertEquals("4839", type("4a8-39", 4, digits = true))
        assertEquals("483920" to 6, codeTyped("", "483 920", 7, 6, digits = true))
    }
}
