package com.phairplay

import com.phairplay.airplay.NowPlayingInfo
import com.phairplay.service.PhotoFrame
import com.phairplay.service.ProtocolState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BackActionResolverTest — Unit tests for the decision behind the Back button.
 *
 * WHY: Back on a television is the ordinary way out of an app. When it finished the
 * activity, the task was removed, `PhairPlayService.onTaskRemoved` stopped every receiver
 * and the device disappeared from every AirPlay and DLNA picker until the app was opened
 * again. The decision therefore has to be provable without a device: the rule is that
 * Back never takes the receiver down.
 *
 * WHY the tests exist at all: [MainActivity] is an AppCompatActivity and cannot be
 * instantiated in a JVM unit test without Robolectric, so the decision was moved into
 * [BackActionResolver] — a plain object with no Android dependencies — where it can be
 * checked for real.
 *
 * Test naming convention: the behaviour in words, as a sentence.
 */
class BackActionResolverTest {

    /**
     * Test: A sub-screen is left before anything else happens.
     *
     * WHY: the diagnostics screen sits on the fragment back stack. Back has to return to
     * the settings below it — not to end the session and not to leave the app.
     */
    @Test
    fun `a sub screen is left first`() {
        val action = BackActionResolver.resolve(backStackEntryCount = 1, sessionActive = false)

        assertEquals(BackActionResolver.BackAction.POP_BACK_STACK, action)
    }

    /**
     * Test: The sub-screen wins even while a session is on screen.
     */
    @Test
    fun `a sub screen wins over a running session`() {
        val action = BackActionResolver.resolve(backStackEntryCount = 2, sessionActive = true)

        assertEquals(BackActionResolver.BackAction.POP_BACK_STACK, action)
    }

    /**
     * Test: Back ends a running session.
     *
     * WHY: the user watches a mirror and presses Back — the mirror has to end, but the
     * receiver stays and advertises again.
     */
    @Test
    fun `back ends a running session`() {
        val action = BackActionResolver.resolve(backStackEntryCount = 0, sessionActive = true)

        assertEquals(BackActionResolver.BackAction.END_SESSION, action)
    }

    /**
     * Test: Back without a session moves the app to the background.
     *
     * WHY: this is the behaviour the Home button has. The app goes away, the receiver
     * keeps advertising.
     */
    @Test
    fun `back without a session moves the app to the background`() {
        val action = BackActionResolver.resolve(backStackEntryCount = 0, sessionActive = false)

        assertEquals(BackActionResolver.BackAction.BACKGROUND, action)
    }

    /**
     * Test: Back has no action that would stop the receiver.
     *
     * WHY this is the regression test of the bug the Back handling fixed: the old
     * behaviour finished the activity, the task was removed and `onTaskRemoved` stopped
     * every receiver. There must be no such action in the decision at all — not as a
     * value, not as a name.
     */
    @Test
    fun `back has no action that stops the receiver`() {
        val actions = BackActionResolver.BackAction.values().map { it.name }

        assertFalse(
            "No Back action may finish the app or stop the receiver, but was: $actions",
            actions.any { it.contains("FINISH") || it.contains("STOP") || it.contains("EXIT") }
        )
    }

    /**
     * Test: A negative back stack count does not open the sub-screen branch.
     */
    @Test
    fun `a negative back stack count is ignored`() {
        val action = BackActionResolver.resolve(backStackEntryCount = -1, sessionActive = false)

        assertEquals(BackActionResolver.BackAction.BACKGROUND, action)
    }

    /**
     * Test: The pairing PIN counts as a session.
     *
     * WHY: the PIN is shown while a sender pairs. Pressing Back in the middle of the
     * pairing has to drop that pairing attempt.
     */
    @Test
    fun `the pairing pin counts as a session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = "4829",
            nowPlaying = null,
            photoFrame = null,
            airPlayState = ProtocolState.ADVERTISING,
            dlnaState = ProtocolState.DISABLED
        )

        assertTrue(active)
    }

    /**
     * Test: The now-playing card counts as a session.
     *
     * WHY: audio-only playback shows the now-playing card instead of the video surface.
     */
    @Test
    fun `the now playing card counts as a session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = NowPlayingInfo(senderName = "MacBook Pro"),
            photoFrame = null,
            airPlayState = ProtocolState.ADVERTISING,
            dlnaState = ProtocolState.DISABLED
        )

        assertTrue(active)
    }

    /**
     * Test: The photo screen counts as a session.
     */
    @Test
    fun `the photo screen counts as a session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = null,
            photoFrame = PhotoFrame(bytes = ByteArray(4), mimeType = "image/jpeg"),
            airPlayState = ProtocolState.ADVERTISING,
            dlnaState = ProtocolState.DISABLED
        )

        assertTrue(active)
    }

    /**
     * Test: A connected AirPlay sender counts as a session.
     */
    @Test
    fun `a connected airplay sender counts as a session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = null,
            photoFrame = null,
            airPlayState = ProtocolState.CONNECTED,
            dlnaState = ProtocolState.DISABLED
        )

        assertTrue(active)
    }

    /**
     * Test: A connected DLNA controller counts as a session.
     */
    @Test
    fun `a connected dlna controller counts as a session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = null,
            photoFrame = null,
            airPlayState = ProtocolState.DISABLED,
            dlnaState = ProtocolState.CONNECTED
        )

        assertTrue(active)
    }

    /**
     * Test: An idle screen is no session.
     *
     * WHY: the everyday case — the receiver advertises and waits. Back must only move
     * the app to the background.
     */
    @Test
    fun `an idle screen is no session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = null,
            photoFrame = null,
            airPlayState = ProtocolState.ADVERTISING,
            dlnaState = ProtocolState.DISABLED
        )

        assertFalse(active)
    }

    /**
     * Test: A receiver in the error state is no session.
     *
     * WHY: an error is not something the user watches — Back must not try to end it.
     */
    @Test
    fun `a receiver in the error state is no session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = null,
            photoFrame = null,
            airPlayState = ProtocolState.ERROR,
            dlnaState = ProtocolState.ERROR
        )

        assertFalse(active)
    }

    /**
     * Test: A disabled receiver is no session.
     */
    @Test
    fun `a disabled receiver is no session`() {
        val active = BackActionResolver.isSessionActive(
            pairingPin = null,
            nowPlaying = null,
            photoFrame = null,
            airPlayState = ProtocolState.DISABLED,
            dlnaState = ProtocolState.DISABLED
        )

        assertFalse(active)
    }
    @Test fun backEndsMiracastPlayback() {
        assertTrue(BackActionResolver.isSessionActive(
            null, null, null, ProtocolState.DISABLED, ProtocolState.DISABLED, ProtocolState.CONNECTED
        ))
    }
}
