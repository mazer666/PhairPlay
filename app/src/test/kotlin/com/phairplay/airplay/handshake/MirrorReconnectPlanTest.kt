package com.phairplay.airplay.handshake

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * MirrorReconnectPlanTest — proves that the receiver waits for the sender when it closes
 * the data connection and opens a new one.
 *
 * WHY: the sender may restart the data connection when it changes the picture size (the
 * phone is rotated, issue #30). The session is still up, so the mirror must not end.
 */
class MirrorReconnectPlanTest {

    @Test fun `a session that is still up waits for the sender`() {
        assertEquals(
            MirrorReconnectPlan.Action.WAIT_FOR_RECONNECT,
            MirrorReconnectPlan.decide(sessionRunning = true, reconnects = 0),
        )
    }

    @Test fun `a session that is over ends the mirror`() {
        assertEquals(
            MirrorReconnectPlan.Action.END_SESSION,
            MirrorReconnectPlan.decide(sessionRunning = false, reconnects = 0),
        )
    }

    @Test fun `a second reconnect ends the mirror`() {
        assertEquals(
            MirrorReconnectPlan.Action.END_SESSION,
            MirrorReconnectPlan.decide(sessionRunning = true, reconnects = MirrorReconnectPlan.MAX_RECONNECTS),
        )
    }

    @Test fun `the receiver never waits more than once`() {
        assertEquals(
            MirrorReconnectPlan.Action.END_SESSION,
            MirrorReconnectPlan.decide(sessionRunning = true, reconnects = 17),
        )
    }
}
