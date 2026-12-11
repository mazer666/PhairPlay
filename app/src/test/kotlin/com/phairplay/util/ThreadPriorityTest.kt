package com.phairplay.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreadPriorityTest {
    @Test fun `block runs and returns even where priorities cannot be changed`() {
        assertEquals(42, ThreadPriority.withPriority(ThreadPriority.DISPLAY) { 42 })
    }

    @Test(expected = IllegalStateException::class)
    fun `exceptions from the block still propagate`() {
        ThreadPriority.withPriority(ThreadPriority.URGENT_AUDIO) { error("boom") }
    }
}
