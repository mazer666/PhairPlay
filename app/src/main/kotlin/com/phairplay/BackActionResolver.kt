package com.phairplay

import com.phairplay.airplay.NowPlayingInfo
import com.phairplay.service.PhotoFrame
import com.phairplay.service.ProtocolState

/**
 * BackActionResolver — decides what the Back button does on the main screen.
 *
 * WHAT: A plain object with two pure functions: [resolve] maps the screen state to the
 * action Back should perform, [isSessionActive] reports whether a session is on screen.
 *
 * WHY: [MainActivity] is an AppCompatActivity and cannot be instantiated in a JVM unit
 * test without Robolectric, so a decision that used to live inside the Activity was
 * untested. Pulling it out here makes it testable in the JVM module and keeps the
 * Activity thin. The rule it encodes: **Back must never take the receiver down** — on a
 * television Back is the ordinary way out of an app, and an exit that stops the receiver
 * makes the device vanish from every AirPlay and DLNA picker until the app is opened again.
 *
 * WHY this package and not `com.phairplay.ui`: the whole `ui` package is excluded from the
 * JVM test module (it needs AndroidX and the resource ids), so a helper living there
 * could never be tested. This file sits next to the Activity it serves.
 *
 * HOW:
 *   - a non-empty fragment back stack wins: Back leaves the sub-screen (the diagnostics
 *     screen) and returns to the screen below it;
 *   - otherwise, if a session is on screen, Back ends that session — the sender's
 *     connection drops and the receiver advertises again;
 *   - otherwise Back moves the task to the back, exactly like the Home button.
 *
 * EXAMPLE:
 *   BackActionResolver.resolve(backStackEntryCount = 0, sessionActive = true)
 *       // → BackAction.END_SESSION
 *   BackActionResolver.resolve(backStackEntryCount = 1, sessionActive = false)
 *       // → BackAction.POP_BACK_STACK
 */
object BackActionResolver {

    /**
     * The three things the Back button can do on the main screen.
     */
    enum class BackAction {
        /** Leave the sub-screen and return to the screen below it. */
        POP_BACK_STACK,

        /** End the running session; the receiver stays up and advertises again. */
        END_SESSION,

        /** Move the app to the background; the receiver stays up and advertises. */
        BACKGROUND
    }

    /**
     * Decides which action the Back button performs.
     *
     * WHY the order: the back stack is checked first, because a sub-screen (the
     * diagnostics screen) has to be left before anything else happens — the owner walks
     * through the settings with the remote and expects to come back to the settings,
     * not to leave the app.
     *
     * @param backStackEntryCount The number of entries on the fragment back stack.
     * @param sessionActive       True while a session is on screen.
     * @return The action Back performs.
     */
    fun resolve(backStackEntryCount: Int, sessionActive: Boolean): BackAction = when {
        backStackEntryCount > 0 -> BackAction.POP_BACK_STACK
        sessionActive -> BackAction.END_SESSION
        else -> BackAction.BACKGROUND
    }

    /**
     * Reports whether a session is on screen right now.
     *
     * WHY these five signals: the pairing PIN is shown before a stream starts, the
     * now-playing card is shown for audio-only playback, the photo screen is shown while
     * a still image is on the television, and the protocol states say that a sender is
     * connected. Each of them means the user is watching something — and pressing Back
     * should end that something instead of only moving the app away.
     *
     * @param pairingPin   The pairing PIN currently shown, or null.
     * @param nowPlaying   The now-playing info currently shown, or null.
     * @param photoFrame   The photo frame currently shown, or null.
     * @param airPlayState The state of the AirPlay receiver.
     * @param dlnaState    The state of the DLNA receiver.
     * @return True while something is on screen.
     */
    fun isSessionActive(
        pairingPin: String?,
        nowPlaying: NowPlayingInfo?,
        photoFrame: PhotoFrame?,
        airPlayState: ProtocolState,
        dlnaState: ProtocolState,
        miracastState: ProtocolState = ProtocolState.DISABLED
    ): Boolean = pairingPin != null ||
        nowPlaying != null ||
        photoFrame != null ||
        airPlayState == ProtocolState.CONNECTED ||
        miracastState == ProtocolState.CONNECTED ||
        dlnaState == ProtocolState.CONNECTED
}
