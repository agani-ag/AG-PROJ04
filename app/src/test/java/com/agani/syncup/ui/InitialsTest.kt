package com.agani.syncup.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Avatar letters: first + last word, one word → two letters; brackets, dots and emoji are left out. */
class InitialsTest {
    @Test
    fun wordsAndSingleNames() {
        assertEquals("GS", initials("Ganesh Saravanan"))
        assertEquals("AG", initials("AG"))
        assertEquals("TE", initials("Test"))
        assertEquals("?", initials("  "))
    }

    @Test
    fun punctuationAndEmojiAreNotLetters() {
        assertEquals("KT", initials("Kavi (test)"))
        assertEquals("JS", initials("J. Smith"))
        assertEquals("RK", initials("R-K"))
        assertEquals("AN", initials("Anu 😊"))
        assertEquals("?", initials("(…)"))
    }
}
