package com.netav.safelauncher.util

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Throttled free Open-Meteo weather client (zero API key required).
 * Updates at most every 10 minutes or when the vehicle moves >= 2 km.
 */
object WeatherHelper {

    private const val MIN_INTERVAL_MS = 10L * 60L * 1000L
    private const val MIN_MOVE_METERS = 2_000.0
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var lastFetchMs = 0L

    @Volatile
    private var lastLat: Double? = null

    @Volatile
    private var lastLon: Double? = null

    @Volatile
    var lastBadge: String = ""
        private set

    fun fetchWeatherBadge(
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis(),
        onResult: (badge: String) -> Unit
    ) {
        val prevLat = lastLat
        val prevLon = lastLon
        val moved = if (prevLat != null && prevLon != null) {
            LiveTripTracker.haversineMeters(prevLat, prevLon, lat, lon) >= MIN_MOVE_METERS
        } else {
            true
        }
        val elapsed = (nowMs - lastFetchMs) >= MIN_INTERVAL_MS

        if (lastBadge.isNotEmpty() && !(moved || elapsed)) {
            onResult(lastBadge)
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
                    "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,weather_code&hourly=precipitation_probability&forecast_hours=3&timezone=auto",
                    lat,
                    lon
                )
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 8000
                }
                if (conn.responseCode in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).readText()
                    val badge = formatBadgeFromJson(raw)
                    if (badge.isNotEmpty()) {
                        lastBadge = badge
                        onResult(badge)
                    }
                }
            } catch (_: Exception) {
                if (lastBadge.isNotEmpty()) onResult(lastBadge)
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun formatBadgeFromJson(rawJson: String): String {
        return try {
            val root = JSONObject(rawJson)
            val cur = root.optJSONObject("current") ?: return ""
            val temp = cur.optDouble("temperature_2m", Double.NaN)
            val code = cur.optInt("weather_code", 0)
            val icon = when (code) {
                0 -> "☀️"
                1, 2, 3 -> "⛅"
                45, 48 -> "🌫️"
                51, 53, 55, 61, 63, 65, 80, 81, 82 -> "🌧️"
                95, 96, 99 -> "⛈️"
                else -> "🌤️"
            }
            if (temp.isFinite()) "${temp.roundToInt()}°C $icon" else icon
        } catch (_: Exception) {
            ""
        }
    }
}
