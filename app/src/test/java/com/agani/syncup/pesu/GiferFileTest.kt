package com.agani.syncup.pesu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Gifer's page files come from gifer.com; nothing else the page asks for is touched. */
class GiferFileTest {
    @Test fun `a page file is taken from gifer itself`() {
        assertEquals("https://gifer.com/static/js/main.b7562003.js", TalkSend.giferOwnFile("https://gifer.b-cdn.net/static/js/main.b7562003.js"))
        assertEquals("https://gifer.com/static/media/icons.svg?v=2", TalkSend.giferOwnFile("https://gifer.b-cdn.net/static/media/icons.svg?v=2"))
    }

    @Test fun `everything else is left to the page`() {
        for (u in listOf("https://gifer.com/en", "https://i.gifer.com/ZKZg.gif", "https://giphy.com/", "https://tenor.com/",
            "http://gifer.b-cdn.net/a.js", "https://gifer.b-cdn.net.example.com/a.js", "https://example.com/?u=https://gifer.b-cdn.net/a.js")) {
            assertNull(u, TalkSend.giferOwnFile(u))
        }
    }
}
