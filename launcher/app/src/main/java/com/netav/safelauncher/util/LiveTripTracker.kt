package com.netav.safelauncher.util

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin real-time trip accumulator.
 * Uses only real GPS coordinates (Haversine) and ignores noise/teleports.
 * Strictly read-only — never writes to vehicle CAN/ECU.
 */
data class LiveTripState(
    val active: Boolean = false,
    val startTimeMs: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val distanceKm: Double = 0.0,
    val maxSpeedKmh: Float = 0f,
    val fixCount: Int = 0
) {
    val avgSpeedKmh: Double
        get() = if (elapsedSeconds > 0L) distanceKm / (elapsedSeconds / 3600.0) else 0.0
}

class LiveTripTracker {

    private var active = false
    private var startTimeMs = 0L
    private var distanceMeters = 0.0
    private var maxSpeedKmh = 0f
    private var fixCount = 0
    private var lastLat: Double? = null
    private var lastLon: Double? = null

    fun isActive(): Boolean = active

    fun start(nowMs: Long = System.currentTimeMillis()) {
        active = true
        startTimeMs = nowMs
        distanceMeters = 0.0
        maxSpeedKmh = 0f
        fixCount = 0
        lastLat = null
        lastLon = null
    }

    fun stop(nowMs: Long = System.currentTimeMillis()): LiveTripState {
        val snap = snapshot(nowMs)
        active = false
        return snap.copy(active = false)
    }

    fun addFix(
        lat: Double,
        lon: Double,
        accuracyMeters: Float = 0f,
        speedKmh: Float? = null
    ): Boolean {
        if (!active) return false
        // Ignore poor fixes (> 50 m accuracy when reported)
        if (accuracyMeters > 50f) return false

        val prevLat = lastLat
        val prevLon = lastLon
        var accepted = false
        if (prevLat != null && prevLon != null) {
            val deltaM = haversineMeters(prevLat, prevLon, lat, lon)
            // Ignore stationary jitter (< 3 m) and bogus jumps (> 500 m single fix)
            if (deltaM in 3.0..500.0) {
                distanceMeters += deltaM
                lastLat = lat
                lastLon = lon
                fixCount++
                accepted = true
            }
        } else {
            lastLat = lat
            lastLon = lon
            fixCount++
            accepted = true
        }
        if (accepted && speedKmh != null && speedKmh.isFinite() && speedKmh >= 0f && speedKmh < 220f) {
            if (speedKmh > maxSpeedKmh) maxSpeedKmh = speedKmh
        }
        return accepted
    }

    fun snapshot(nowMs: Long = System.currentTimeMillis()): LiveTripState {
        val elapsedSec = if (startTimeMs > 0L) ((nowMs - startTimeMs) / 1000L).coerceAtLeast(0L) else 0L
        return LiveTripState(
            active = active,
            startTimeMs = startTimeMs,
            elapsedSeconds = elapsedSec,
            distanceKm = distanceMeters / 1000.0,
            maxSpeedKmh = maxSpeedKmh,
            fixCount = fixCount
        )
    }

    companion object {
        private const val EARTH_RADIUS_M = 6_371_000.0

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2.0) * sin(dLon / 2.0)
            val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
            return EARTH_RADIUS_M * c
        }

        fun formatElapsed(seconds: Long): String {
            val s = seconds.coerceAtLeast(0L)
            val h = s / 3600L
            val m = (s % 3600L) / 60L
            val sec = s % 60L
            return if (h > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
            } else {
                String.format(Locale.US, "%02d:%02d", m, sec)
            }
        }
    }
}
