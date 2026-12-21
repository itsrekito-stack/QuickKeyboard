package com.quickkeyboard.ime

import org.junit.Assert.*
import org.junit.Test

class SelectionTrailTest {
    @Test fun delayedAcknowledgmentsKeepPredictedCursor() {
        val trail = SelectionTrail()
        trail.record(0, 0, 1)
        trail.record(1, 1, 2)
        trail.record(2, 2, 3)
        assertTrue(trail.acknowledge(0, 0, 1, 1))
        assertTrue(trail.acknowledge(1, 1, 3, 3))
        assertFalse(trail.acknowledge(3, 3, 1, 1))
    }

    @Test fun externalSelectionsAreNotAcknowledged() {
        val trail = SelectionTrail()
        trail.record(5, 5, 6)
        assertFalse(trail.acknowledge(5, 5, 3, 3))
        assertFalse(trail.acknowledge(5, 5, 5, 6))
        trail.clear()
        assertFalse(trail.acknowledge(5, 5, 6, 6))
    }
}
