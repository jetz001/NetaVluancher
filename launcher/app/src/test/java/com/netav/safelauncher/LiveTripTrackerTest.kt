package com.netav.safelauncher

import com.netav.safelauncher.util.LiveTripTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTripTrackerTest {

    @Test
    fun accumulatesDistanceAndIgnoresNoiseAndTeleports() {
        val tracker = LiveTripTracker()
        tracker.start(nowMs = 1_000L)
        assertTrue(tracker.isActive())

        // First valid fix in Bangkok
        assertTrue(tracker.addFix(13.7563, 100.5018, accuracyMeters = 8f, speedKmh = 40f))
        // Tiny jitter (< 3m) ignored from distance
        tracker.addFix(13.756305, 100.501805, accuracyMeters = 8f, speedKmh = 42f)
        // Normal move (~111m north)
        tracker.addFix(13.7573, 100.5018, accuracyMeters = 10f, speedKmh = 55f)
        // Poor accuracy fix ignored
        assertFalse(tracker.addFix(13.7583, 100.5018, accuracyMeters = 120f, speedKmh = 60f))
        // Huge teleport jump (> 500m) ignored
        tracker.addFix(13.8000, 100.5018, accuracyMeters = 10f, speedKmh = 60f)

        val snap = tracker.stop(nowMs = 61_000L)
        assertFalse(snap.active)
        assertEquals(60L, snap.elapsedSeconds)
        assertTrue("Expected ~0.111 km, got ${snap.distanceKm}", snap.distanceKm in 0.10..0.13)
        assertEquals(55f, snap.maxSpeedKmh, 0.01f)
    }

    @Test
    fun formatsElapsedTime() {
        assertEquals("00:05", LiveTripTracker.formatElapsed(5L))
        assertEquals("05:12", LiveTripTracker.formatElapsed(312L))
        assertEquals("1:05:12", LiveTripTracker.formatElapsed(3912L))
    }
}
