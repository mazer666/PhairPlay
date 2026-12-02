package com.phairplay.airplay.handshake

/**
 * MirrorReconnectPlan — decides what the reader does when the data connection ends.
 *
 * WHY: the sender may close the data connection and open a new one when it changes the
 * picture size — the phone is rotated (issue #30). The session is still up, so the
 * receiver waits for the new connection instead of ending the mirror.
 *
 * The decision is a pure function, so that it can be tested without a socket.
 *
 * Example:
 *   if (MirrorReconnectPlan.decide(sessionRunning = true, reconnects = 0) ==
 *       MirrorReconnectPlan.Action.END_SESSION) {
 *       return
 *   }
 */
internal object MirrorReconnectPlan {

    /**
     * What the reader does when the data connection ended.
     */
    enum class Action {
        /** End the mirror — the session is over, or the sender does not come back. */
        END_SESSION,

        /** Wait for the connection that the sender opens again. */
        WAIT_FOR_RECONNECT,
    }

    /**
     * How often the sender may open a new data connection within one session.
     *
     * WHY ONE: a sender that reconnects again and again would keep the mirror alive
     * forever and the receiver would never notice that the session is over. One
     * reconnect covers the rotation — the second end is the end.
     */
    const val MAX_RECONNECTS = 1

    /**
     * Decides what to do when the data connection ended.
     *
     * @param sessionRunning true while the session is still up
     * @param reconnects      how many reconnects already happened in this session
     */
    fun decide(sessionRunning: Boolean, reconnects: Int): Action =
        if (sessionRunning && reconnects < MAX_RECONNECTS) {
            Action.WAIT_FOR_RECONNECT
        } else {
            Action.END_SESSION
        }
}
