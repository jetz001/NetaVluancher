package com.netav.safelauncher.util

data class NmeaFix(
    val valid: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedKmh: Float? = null,
    val satellites: Int? = null,
    val hdop: Float? = null,
    val sentenceType: String = ""
)

/**
 * Pure Kotlin NMEA 0183 parser for USB GPS receivers such as VK-162 (u-blox 7, 9600 bps).
 * Supports $GPRMC / $GNRMC (lat, lon, speed) and $GPGGA / $GNGGA (lat, lon, satellites, HDOP).
 */
object NmeaParser {

    fun hasValidChecksum(line: String): Boolean {
        val trimmed = line.trim()
        if (!trimmed.startsWith("$")) return false
        val starIdx = trimmed.indexOf('*')
        if (starIdx < 0 || starIdx + 2 >= trimmed.length) return true // allow checksum-less test lines
        val payload = trimmed.substring(1, starIdx)
        val expectedHex = trimmed.substring(starIdx + 1, starIdx + 3)
        val expected = expectedHex.toIntOrNull(16) ?: return false
        var actual = 0
        for (ch in payload) {
            actual = actual xor ch.code
        }
        return actual == expected
    }

    fun parseLine(rawLine: String?): NmeaFix? {
        if (rawLine.isNullOrBlank()) return null
        val line = rawLine.trim()
        if (!line.startsWith("$") || !hasValidChecksum(line)) return null
        val core = line.substringBefore('*')
        val parts = core.split(',')
        if (parts.isEmpty()) return null
        val type = parts[0].uppercase()

        return when {
            type.endsWith("RMC") && parts.size >= 8 -> parseRmc(type, parts)
            type.endsWith("GGA") && parts.size >= 9 -> parseGga(type, parts)
            else -> null
        }
    }

    private fun parseRmc(type: String, parts: List<String>): NmeaFix {
        val statusValid = parts[2].equals("A", ignoreCase = true)
        if (!statusValid) return NmeaFix(valid = false, sentenceType = type)
        val lat = parseDegreeMinute(parts[3], parts[4])
        val lon = parseDegreeMinute(parts[5], parts[6])
        val knots = parts[7].toFloatOrNull()
        val speedKmh = knots?.let { (it * 1.852f).coerceAtLeast(0f) }
        return NmeaFix(
            valid = lat != null && lon != null,
            latitude = lat,
            longitude = lon,
            speedKmh = speedKmh,
            sentenceType = type
        )
    }

    private fun parseGga(type: String, parts: List<String>): NmeaFix {
        val fixQuality = parts[6].toIntOrNull() ?: 0
        val sats = parts[7].toIntOrNull()
        val hdop = parts[8].toFloatOrNull()
        if (fixQuality <= 0) return NmeaFix(valid = false, satellites = sats, hdop = hdop, sentenceType = type)
        val lat = parseDegreeMinute(parts[2], parts[3])
        val lon = parseDegreeMinute(parts[4], parts[5])
        return NmeaFix(
            valid = lat != null && lon != null,
            latitude = lat,
            longitude = lon,
            satellites = sats,
            hdop = hdop,
            sentenceType = type
        )
    }

    /** Converts NMEA ddmm.mmmm / dddmm.mmmm + hemisphere (N/S/E/W) to decimal degrees. */
    fun parseDegreeMinute(value: String?, hemisphere: String?): Double? {
        if (value.isNullOrBlank() || hemisphere.isNullOrBlank()) return null
        val dot = value.indexOf('.')
        if (dot < 2) return null
        val degLen = dot - 2
        val deg = value.substring(0, degLen).toDoubleOrNull() ?: return null
        val min = value.substring(degLen).toDoubleOrNull() ?: return null
        var decimal = deg + (min / 60.0)
        val h = hemisphere.trim().uppercase()
        if (h == "S" || h == "W") decimal = -decimal
        return decimal
    }
}
