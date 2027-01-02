package com.agani.syncup.calls

import org.junit.Assert.assertEquals
import org.junit.Test

/** The other side sees me the right way up however I hold the phone, also with rotation locked (CallCamera.kt). */
class CallCameraTest {
    @Test fun theSensorSaysHowThePhoneIsHeld() {
        assertEquals(0, heldAs(0, -1))
        assertEquals(0, heldAs(359, 90))
        assertEquals(0, heldAs(330, 90))
        assertEquals(270, heldAs(90, 0))  // its left side up: the screen would turn the other way
        assertEquals(180, heldAs(180, 0))
        assertEquals(90, heldAs(270, 0))
        assertEquals(90, heldAs(299, 0))
    }

    @Test fun inBetweenAndFlatItStaysAsItWas() {
        assertEquals(0, heldAs(45, 0))
        assertEquals(270, heldAs(45, 270))
        assertEquals(90, heldAs(315, 90))
        assertEquals(90, heldAs(-1, 90))  // flat on the table
        assertEquals(-1, heldAs(-1, -1))
        assertEquals(-1, heldAs(45, -1))
    }

    @Test fun nothingIsAddedWhenTheScreenTurnedToo() {
        for (side in listOf(0, 90, 180, 270)) for (front in listOf(true, false)) assertEquals(0, turnBy(side, side, front))
        assertEquals(0, turnBy(-1, 90, true))  // not known: as the screen is
    }

    @Test fun theLockedScreenIsMadeUpFor() {
        // As the library does it: front = sensor + screen, back = sensor - screen (a sensor sits at 270 and 90).
        fun front(screen: Int) = (270 + screen) % 360
        fun back(screen: Int) = (90 + 360 - screen) % 360
        for (held in listOf(0, 90, 180, 270)) for (screen in listOf(0, 90, 180, 270)) {
            assertEquals(front(held), (front(screen) + turnBy(held, screen, true)) % 360)
            assertEquals(back(held), (back(screen) + turnBy(held, screen, false)) % 360)
        }
    }
}
