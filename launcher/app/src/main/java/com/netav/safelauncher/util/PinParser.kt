package com.netav.safelauncher.util

data class ParsedPin(
    val name: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * Pure Kotlin parser for locations shared from Organic Maps / Google Maps / Waze.
 * Supports decimal "13.9765, 100.3359", "geo:lat,lon?q=...", and DMS "13°58'35.41\"N 100°20'09.31\"E".
 */
object PinParser {

    private val DECIMAL_REGEX = Regex("""(-?\d{1,2}\.\d{3,})\s*[, ]\s*(-?\d{1,3}\.\d{3,})""")
    private val DMS_REGEX = Regex(
        """(\d{1,2})°(\d{1,2})'(\d{1,2}(?:\.\d+)?)"?\s*([NS])\s+(\d{1,3})°(\d{1,2})'(\d{1,2}(?:\.\d+)?)"?\s*([EW])""",
        RegexOption.IGNORE_CASE
    )
    private val GEO_LABEL_REGEX = Regex("""\(([^)]+)\)""")

    fun parseSharedText(raw: String?, fallbackName: String = "หมุดที่บันทึก"): ParsedPin? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim()

        val nameFromParens = GEO_LABEL_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()
        val firstLine = text.lineSequence()
            .map { it.trim() }
            .firstOrNull {
                it.isNotEmpty() &&
                    !it.startsWith("http", ignoreCase = true) &&
                    !it.startsWith("geo:", ignoreCase = true) &&
                    !it.startsWith("om:", ignoreCase = true) &&
                    !DECIMAL_REGEX.containsMatchIn(it) &&
                    !DMS_REGEX.containsMatchIn(it)
            }
        val cleanName = (nameFromParens ?: firstLine ?: fallbackName).take(40)

        DMS_REGEX.find(text)?.let { m ->
            val lat = dmsToDecimal(
                m.groupValues[1].toDouble(),
                m.groupValues[2].toDouble(),
                m.groupValues[3].toDouble(),
                m.groupValues[4]
            )
            val lon = dmsToDecimal(
                m.groupValues[5].toDouble(),
                m.groupValues[6].toDouble(),
                m.groupValues[7].toDouble(),
                m.groupValues[8]
            )
            if (isValidLatLon(lat, lon)) return ParsedPin(cleanName, lat, lon)
        }

        DECIMAL_REGEX.find(text)?.let { m ->
            val lat = m.groupValues[1].toDoubleOrNull() ?: return null
            val lon = m.groupValues[2].toDoubleOrNull() ?: return null
            if (isValidLatLon(lat, lon)) return ParsedPin(cleanName, lat, lon)
        }

        return null
    }

    private fun dmsToDecimal(deg: Double, min: Double, sec: Double, hemi: String): Double {
        val dec = deg + (min / 60.0) + (sec / 3600.0)
        return if (hemi.equals("S", true) || hemi.equals("W", true)) -dec else dec
    }

    private fun isValidLatLon(lat: Double, lon: Double): Boolean =
        lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)
}
