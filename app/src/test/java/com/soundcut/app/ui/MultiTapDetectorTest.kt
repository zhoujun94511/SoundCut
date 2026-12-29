package com.soundcut.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiTapDetectorTest {

    @Test
    fun threeTapsWithinWindowTriggersOnceAndResets() {
        val detector = MultiTapDetector(requiredTaps = 3, windowMs = 1_200L)
        assertFalse(detector.onTap(1_000L))
        assertFalse(detector.onTap(1_400L))
        assertTrue(detector.onTap(1_900L))

        // Counter resets after firing; next two taps do not fire until a third arrives
        assertFalse(detector.onTap(2_100L))
        assertFalse(detector.onTap(2_300L))
        assertTrue(detector.onTap(2_500L))
    }

    @Test
    fun expiredWindowRestartsCountFromCurrentTap() {
        val detector = MultiTapDetector(requiredTaps = 3, windowMs = 1_200L)
        assertFalse(detector.onTap(1_000L))
        assertFalse(detector.onTap(1_500L))
        // 2_300 - 1_000 = 1_300ms > 1_200ms -> window expired, counts as tap #1
        assertFalse(detector.onTap(2_300L))
        assertFalse(detector.onTap(2_800L))
        assertTrue(detector.onTap(3_200L))
    }
}
