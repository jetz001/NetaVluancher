package com.netav.safelauncher.util

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin real-time trip accumulator with Eager-Start + Quality-Filter-on-Close.
 * Starts automatically when entering the car, checkpoints across power-offs, and discards
 * tiny "garbage" sessions (< 0.3 km with no SOC change) when closed.
 * Strictly read-only — never writes to vehicle CAN/ECU.
 */
data class LiveTripState(
    val active: Boolean = false,
    val startTimeMs: Long = 0L,
    val lastUpdateMs: Long = 0L,
    val lastMovedTimeMs: Long = 0L,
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
    private var lastUpdateMs = 0L
    private var lastMovedTimeMs = 0L
    private var distanceMeters = 0.0
    private var maxSpeedKmh = 0f
    private var fixCount = 0
    private var lastLat: Double? = null
    private var lastLon: Double? = null

    fun isActive(): Boolean = active

    fun start(nowMs: Long = System.currentTimeMillis()) {
        active = true
        startTimeMs = nowMs
        lastUpdateMs = nowMs
        lastMovedTimeMs = nowMs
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
        speedKmh: Float? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!active) return false
        // Ignore poor fixes (> 50 m accuracy when reported)
        if (accuracyMeters > 50f) return false

        val prevLat = lastLat
        val prevLon = lastLon
        var accepted = false
        if (prevLat != null && prevLon != null) {
            val deltaM = haversineMeters(prevLat, prevLon, lat, lon)
            val parkedDrift = speedKmh != null && speedKmh < 1.5f && deltaM < 15.0
            // Ignore stationary GPS drift (< 6 m, or < 15 m while speed < 1.5 km/h) and bogus jumps (> 500 m)
            if (!parkedDrift && deltaM in 6.0..500.0) {
                distanceMeters += deltaM
                lastLat = lat
                lastLon = lon
                lastUpdateMs = nowMs
                lastMovedTimeMs = nowMs
                fixCount++
                accepted = true
            }
        } else {
            lastLat = lat
            lastLon = lon
            lastUpdateMs = nowMs
            lastMovedTimeMs = nowMs
            fixCount++
            accepted = true
        }
        if (accepted && speedKmh != null && speedKmh.isFinite() && speedKmh >= 0f && speedKmh < 220f) {
            if (speedKmh > maxSpeedKmh) maxSpeedKmh = speedKmh
        }
        return accepted
    }

    fun isIdleTimedOut(nowMs: Long, idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS): Boolean =
        active && lastMovedTimeMs > 0L && (nowMs - lastMovedTimeMs) >= idleTimeoutMs

    fun isStaleOnLaunch(nowMs: Long, staleMs: Long = DEFAULT_STALE_MS): Boolean =
        active && lastUpdateMs > 0L && (nowMs - lastUpdateMs) >= staleMs

    fun serializeCheckpoint(): String {
        val latStr = lastLat?.toString() ?: ""
        val lonStr = lastLon?.toString() ?: ""
        return listOf(
            if (active) "1" else "0",
            startTimeMs.toString(),
            lastUpdateMs.toString(),
            lastMovedTimeMs.toString(),
            distanceMeters.toString(),
            maxSpeedKmh.toString(),
            fixCount.toString(),
            latStr,
            lonStr
        ).joinToString("|")
    }

    fun restoreCheckpoint(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return try {
            val parts = raw.split("|")
            if (parts.size < 9 || parts[0] != "1") return false
            active = true
            startTimeMs = parts[1].toLong()
            lastUpdateMs = parts[2].toLong()
            lastMovedTimeMs = parts[3].toLong()
            distanceMeters = parts[4].toDouble().coerceAtLeast(0.0)
            maxSpeedKmh = parts[5].toFloat()
            fixCount = parts[6].toInt()
            lastLat = parts[7].toDoubleOrNull()
            lastLon = parts[8].toDoubleOrNull()
            startTimeMs > 0L
        } catch (_: Exception) {
            false
        }
    }

    fun snapshot(nowMs: Long = System.currentTimeMillis()): LiveTripState {
        val elapsedSec = if (startTimeMs > 0L) ((nowMs - startTimeMs) / 1000L).coerceAtLeast(0L) else 0L
        return LiveTripState(
            active = active,
            startTimeMs = startTimeMs,
            lastUpdateMs = lastUpdateMs,
            lastMovedTimeMs = lastMovedTimeMs,
            elapsedSeconds = elapsedSec,
            distanceKm = distanceMeters / 1000.0,
            maxSpeedKmh = maxSpeedKmh,
            fixCount = fixCount
        )
    }

    companion object {
        private const val EARTH_RADIUS_M = 6_371_000.0
        const val DEFAULT_MIN_KEEP_DISTANCE_KM = 0.30
        const val DEFAULT_IDLE_TIMEOUT_MS = 20L * 60L * 1000L
        const val DEFAULT_STALE_MS = 30L * 60L * 1000L

        /** Quality filter: keep real trips and discard short door-open/yard-move garbage. */
        fun shouldKeepTrip(
            distanceKm: Double,
            socStartPercent: Double? = null,
            socEndPercent: Double? = null,
            minDistanceKm: Double = DEFAULT_MIN_KEEP_DISTANCE_KM
        ): Boolean {
            if (distanceKm >= minDistanceKm) return true
            if (socStartPercent != null && socEndPercent != null && (socStartPercent - socEndPercent) >= 1.0) {
                return true
            }
            return false
        }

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
