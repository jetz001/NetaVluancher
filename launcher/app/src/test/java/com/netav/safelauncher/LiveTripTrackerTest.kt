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
        assertTrue(tracker.addFix(13.7563, 100.5018, accuracyMeters = 8f, speedKmh = 40f, nowMs = 2_000L))
        // Tiny jitter (< 3m) ignored from distance
        tracker.addFix(13.756305, 100.501805, accuracyMeters = 8f, speedKmh = 42f, nowMs = 3_000L)
        // Normal move (~111m north)
        tracker.addFix(13.7573, 100.5018, accuracyMeters = 10f, speedKmh = 55f, nowMs = 10_000L)
        // Poor accuracy fix ignored
        assertFalse(tracker.addFix(13.7583, 100.5018, accuracyMeters = 120f, speedKmh = 60f, nowMs = 15_000L))
        // Huge teleport jump (> 500m) ignored
        tracker.addFix(13.8000, 100.5018, accuracyMeters = 10f, speedKmh = 60f, nowMs = 20_000L)

        val snap = tracker.stop(nowMs = 61_000L)
        assertFalse(snap.active)
        assertEquals(60L, snap.elapsedSeconds)
        assertTrue("Expected ~0.111 km, got ${snap.distanceKm}", snap.distanceKm in 0.10..0.13)
        assertEquals(55f, snap.maxSpeedKmh, 0.01f)
    }

    @Test
    fun qualityFilterDiscardsGarbageAndKeepsRealTrips() {
        // Opening car door / moving in driveway -> discarded
        assertFalse(LiveTripTracker.shouldKeepTrip(distanceKm = 0.05))
        assertFalse(LiveTripTracker.shouldKeepTrip(distanceKm = 0.25, socStartPercent = 80.0, socEndPercent = 80.0))
        // Real drive (>= 0.3 km) -> kept
        assertTrue(LiveTripTracker.shouldKeepTrip(distanceKm = 0.35))
        // Meaningful SOC drop even without GPS -> kept
        assertTrue(LiveTripTracker.shouldKeepTrip(distanceKm = 0.0, socStartPercent = 80.0, socEndPercent = 78.0))
    }

    @Test
    fun detectsIdleTimeoutAndStaleCheckpointOnLaunch() {
        val tracker = LiveTripTracker()
        tracker.start(nowMs = 1_000L)
        tracker.addFix(13.7563, 100.5018, accuracyMeters = 8f, speedKmh = 30f, nowMs = 60_000L)

        assertFalse(tracker.isIdleTimedOut(nowMs = 10 * 60_000L))
        assertTrue(tracker.isIdleTimedOut(nowMs = 22 * 60_000L))
        assertFalse(tracker.isStaleOnLaunch(nowMs = 20 * 60_000L))
        assertTrue(tracker.isStaleOnLaunch(nowMs = 35 * 60_000L))

        val saved = tracker.serializeCheckpoint()
        val restored = LiveTripTracker()
        assertTrue(restored.restoreCheckpoint(saved))
        assertTrue(restored.isActive())
        assertEquals(60_000L, restored.snapshot(120_000L).lastMovedTimeMs)
    }

    @Test
    fun formatsElapsedTime() {
        assertEquals("00:05", LiveTripTracker.formatElapsed(5L))
        assertEquals("05:12", LiveTripTracker.formatElapsed(312L))
        assertEquals("1:05:12", LiveTripTracker.formatElapsed(3912L))
    }
}
