package com.proxdash

import com.proxdash.data.LivePoller
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePollerTest {
    @Test fun oneLoopPauseResumeAndBoundedHistory() = runBlocking {
        val ticks = Channel<Unit>(Channel.UNLIMITED)
        val poller = LivePoller<Int>(capacity = 3, wait = { ticks.receive() })
        var calls = 0
        val fetch: suspend () -> Int = { ++calls }
        val success: (Int) -> Unit = {}
        val failure: (Exception) -> Unit = { throw it }
        assertTrue(poller.start(this, 5_000, fetch, success, failure))
        assertFalse(poller.start(this, 5_000, fetch, success, failure))
        awaitCalls(1) { calls }
        for (target in 2..5) {
            ticks.send(Unit)
            awaitCalls(target) { calls }
        }
        assertEquals(listOf(3, 4, 5), poller.history.value)
        poller.stop()
        delay(20)
        assertEquals(5, calls)
        assertTrue(poller.start(this, 5_000, fetch, success, failure))
        awaitCalls(6) { calls }
        assertEquals(listOf(4, 5, 6), poller.history.value)
        poller.clear()
        assertTrue(poller.history.value.isEmpty())
    }

    @Test fun backoffDoublesAndCaps() {
        assertEquals(5_000L, LivePoller.backoffDelayMillis(5_000, 0))
        assertEquals(10_000L, LivePoller.backoffDelayMillis(5_000, 1))
        assertEquals(40_000L, LivePoller.backoffDelayMillis(5_000, 3))
        assertEquals(60_000L, LivePoller.backoffDelayMillis(30_000, 10))
    }

    private suspend fun awaitCalls(expected: Int, count: () -> Int) = withTimeout(2_000) {
        while (count() < expected) delay(1)
    }
}
