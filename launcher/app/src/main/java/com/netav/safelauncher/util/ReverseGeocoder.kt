package com.netav.safelauncher.util

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Throttled Reverse Geocoder converting (lat, lon) -> short Thai place name.
 * Uses free OpenStreetMap Nominatim (no API key required) with rate-limiting (>= 20s or >= 150m)
 * so mobile hotspot data stays minimal and Nominatim usage policies are respected.
 */
object ReverseGeocoder {

    private const val MIN_INTERVAL_MS = 20_000L
    private const val MIN_MOVE_METERS = 150.0

    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var lastFetchMs = 0L

    @Volatile
    private var lastLat: Double? = null

    @Volatile
    private var lastLon: Double? = null

    @Volatile
    private var lastPlaceText: String = ""

    fun lookupPlaceThai(
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis(),
        force: Boolean = false,
        onResult: (placeText: String) -> Unit
    ) {
        val prevLat = lastLat
        val prevLon = lastLon
        val movedEnough = if (prevLat != null && prevLon != null) {
            LiveTripTracker.haversineMeters(prevLat, prevLon, lat, lon) >= MIN_MOVE_METERS
        } else {
            true
        }
        val elapsedEnough = (nowMs - lastFetchMs) >= MIN_INTERVAL_MS

        if (!force && lastPlaceText.isNotEmpty() && !(movedEnough && elapsedEnough)) {
            onResult(lastPlaceText)
            return
        }

        lastFetchMs = nowMs
        lastLat = lat
        lastLon = lon

        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val urlStr = String.format(
                    Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.6f&lon=%.6f&zoom=16&accept-language=th",
                    lat,
                    lon
                )
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "NetaVSafeLauncher/1.0 (https://github.com/jetz001/NetaVluancher)")
                }
                if (conn.responseCode in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).readText()
                    val formatted = formatShortThaiAddress(raw)
                    if (formatted.isNotEmpty()) {
                        lastPlaceText = formatted
                        onResult(formatted)
                    }
                }
            } catch (_: Exception) {
                if (lastPlaceText.isNotEmpty()) onResult(lastPlaceText)
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun formatShortThaiAddress(jsonRaw: String): String {
        return try {
            val root = JSONObject(jsonRaw)
            val addr = root.optJSONObject("address")
            if (addr != null) {
                val place = addr.optString("amenity")
                    .ifBlank { addr.optString("building") }
                    .ifBlank { addr.optString("shop") }
                    .ifBlank { addr.optString("road") }
                    .ifBlank { addr.optString("neighbourhood") }
                val subDistrict = addr.optString("suburb")
                    .ifBlank { addr.optString("quarter") }
                    .ifBlank { addr.optString("village") }
                    .ifBlank { addr.optString("town") }
                val district = addr.optString("city_district")
                    .ifBlank { addr.optString("county") }
                    .ifBlank { addr.optString("municipality") }
                val province = addr.optString("state")
                    .ifBlank { addr.optString("province") }
                    .ifBlank { addr.optString("city") }
                val parts = listOf(place, subDistrict, district, province)
                    .filter { it.isNotBlank() }
                    .distinct()
                if (parts.isNotEmpty()) return parts.joinToString(" · ")
            }
            root.optString("display_name").split(',').take(4).joinToString(" · ").trim()
        } catch (_: Exception) {
            ""
        }
    }
}
