package com.bettermifitness.sync.notification

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

class IslandProgressTest {
    @Test
    fun progressDoesNotGoBackWhenAStaleUpdateArrives() {
        val running = IslandProgress.start(8).advance(4, "Sleep")
        assertSame(running, running.advance(1, "Steps"))
        assertEquals(50, running.percent)
    }

    @Test
    fun failedRunKeepsItsProgressAndIgnoresLateUpdates() {
        val failed = IslandProgress.start(5).advance(2, "Sleep").finish(false)
        assertEquals(40, failed.percent)
        assertFalse(failed.result!!)
        assertSame(failed, failed.advance(5, "Weight"))
    }

    @Test
    fun successfulRunFinishesAtOneHundredPercent() {
        assertEquals(100, IslandProgress.start(5).advance(2, "Sleep").finish(true).percent)
    }
}
