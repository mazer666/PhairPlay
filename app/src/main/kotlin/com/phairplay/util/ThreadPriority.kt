package com.phairplay.util

/**
 * ThreadPriority — runs a long, blocking real-time loop at a raised Linux thread priority (3.9).
 *
 * WHY: the mirror reader/decoder and the audio playback loop run on Dispatchers.IO threads at
 * normal priority, so background work on the TV (store updates, other apps' I/O) competes with
 * them on the TV's few CPU cores. Raising the priority while the loop runs, and restoring it
 * afterwards, keeps a pooled IO thread from staying elevated for unrelated work.
 *
 * HOW:
 *   scope.launch(Dispatchers.IO) {
 *       ThreadPriority.withPriority(ThreadPriority.DISPLAY) { runDecoder() }
 *   }
 *
 * Failures to read or set the priority (JVM tests, restricted devices) are ignored: the loop then
 * runs at the priority it had in 3.8.
 */
object ThreadPriority {

    /** android.os.Process.THREAD_PRIORITY_DISPLAY (-4): used by the system for display work. */
    const val DISPLAY = -4

    /** android.os.Process.THREAD_PRIORITY_URGENT_AUDIO (-19): used for real-time audio threads. */
    const val URGENT_AUDIO = -19

    /**
     * Runs [block] with the calling thread's priority set to [priority], then restores the previous
     * value even if [block] throws.
     */
    inline fun <T> withPriority(priority: Int, block: () -> T): T {
        val previous = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()
        val raised = previous != null && runCatching { android.os.Process.setThreadPriority(priority) }.isSuccess
        try {
            return block()
        } finally {
            if (raised && previous != null) runCatching { android.os.Process.setThreadPriority(previous) }
        }
    }
}
