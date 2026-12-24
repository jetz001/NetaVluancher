package com.netav.safelauncher.obd

/**
 * Pure Kotlin parser & read-only safety guard for ELM327 OBD2 responses.
 */
object Elm327Parser {

    /**
     * Strict read-only guard: allows AT init/voltage commands and OBD/UDS read modes (01, 03, 09, 22).
     * Explicitly rejects write/clear/security/reset UDS services (10/11/14/27/2E/2F/31/34/36/3D).
     */
    fun isReadOnlyCommand(rawCommand: String): Boolean {
        val cmd = rawCommand.trim().uppercase().replace(" ", "")
        if (cmd.isEmpty()) return false
        if (cmd.startsWith("AT")) {
            val allowedAt = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATH1", "ATSP0", "ATSP6", "ATSP7", "ATRV", "ATI", "ATDP")
            if (allowedAt.contains(cmd)) return true
            // Read-only CAN header selection (e.g. ATSH7E4) for passive Mode 22 probing
            if (cmd.matches(Regex("ATSH[0-9A-F]{3}"))) return true
            // Read-only ELM327 RX wait timeout (e.g. ATST19 = 100ms) — adapter-only, never touches ECU
            if (cmd.matches(Regex("ATST[0-9A-F]{2}"))) return true
            return false
        }
        if (cmd.length < 2) return false
        val service = cmd.substring(0, 2)
        return service in setOf("01", "03", "09", "22")
    }

    /** Parses `AT RV` output such as "12.6V", "14.1 V", or "12.4v" into Double volts. */
    fun parseAtRvVoltage(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""(\d{1,2}\.\d{1,2})\s*[Vv]?""").find(raw) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return if (value in 6.0..20.0) value else null
    }

    /**
     * Parses a single UDS positive response (62 XX YY ...) into raw data bytes after the DID.
     * Supports both compact header-on frames ("7EA0462F0152C") and spaced frames ("62 F0 15 2C").
     */
    fun parseUdsMode22Bytes(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        val compact = raw.uppercase()
            .replace(">", "")
            .replace("\r", "")
            .replace("\n", "")
            .replace(" ", "")
        // Handle single-frame ISO-TP with 3-hex CAN ID prefix e.g. 7EA0462F0152C (len=0x04 -> 4 bytes: 62 F0 15 2C)
        val sfMatch = Regex("""7E[8-F]([0-7][0-9A-F])(62[0-9A-F]{4}[0-9A-F]*)""").find(compact)
        if (sfMatch != null) {
            val frameLen = sfMatch.groupValues[1].toIntOrNull(16) ?: 0
            val payloadHex = sfMatch.groupValues[2]
            val dataByteCount = (frameLen - 3).coerceAtLeast(0)
            if (payloadHex.length >= 6 + dataByteCount * 2) {
                val dataHex = payloadHex.substring(6, 6 + dataByteCount * 2)
                return dataHex.chunked(2).mapNotNull { it.toIntOrNull(16) }
            }
        }
        // Multi-frame ISO-TP (ISO 15765-2): First Frame = 7E[8-F] 10 LL + exactly 6 data bytes (12 hex chars),
        // followed by Consecutive Frames = 7E[8-F] 2X + up to 7 data bytes (14 hex chars)
        val mfMatch = Regex("""7E[8-F]10([0-9A-F]{2})(62[0-9A-F]{4}[0-9A-F]{6})""").find(compact)
        if (mfMatch != null) {
            val totalLen = mfMatch.groupValues[1].toIntOrNull(16) ?: 0
            val stream = StringBuilder(mfMatch.groupValues[2])
            val rest = compact.substring(mfMatch.range.last + 1)
            val cleanedRest = rest.replace(Regex("""7E[8-F]2[0-9A-F]"""), "")
            stream.append(cleanedRest)
            val dataByteCount = (totalLen - 3).coerceAtLeast(0)
            val neededHex = 6 + dataByteCount * 2
            if (stream.length >= neededHex) {
                return stream.substring(6, neededHex).chunked(2).mapNotNull { it.toIntOrNull(16) }
            }
        }
        // Spaced fallback: "62 F1 90 03 E8"
        val tokens = raw.uppercase()
            .replace(">", " ")
            .replace("\r", " ")
            .replace("\n", " ")
            .split(Regex("\\s+"))
            .filter { it.matches(Regex("[0-9A-F]{2}")) }
        val idx = tokens.indexOf("62")
        if (idx < 0 || tokens.size <= idx + 3) return emptyList()
        return tokens.subList(idx + 3, tokens.size).mapNotNull { it.toIntOrNull(16) }
    }

    /** Verified on real Neta V (7E4 -> 7EA): 22F015 returns 1 byte exact HV SOC% (0x2C = 44%). */
    fun parseHvSocPercent(raw: String?): Int? {
        val bytes = parseUdsMode22Bytes(raw)
        if (bytes.isEmpty()) return null
        val soc = bytes[0]
        return if (soc in 0..100) soc else null
    }

    /** Verified on real Neta V (7E4 -> 7EA): 220114 returns remaining range km * 10 (0x070A=180.2km, 0x0B9A=297.0km). */
    fun parseRangeKm(raw: String?): Double? {
        val bytes = parseUdsMode22Bytes(raw)
        if (bytes.size < 2) return null
        val rawVal = (bytes[0] shl 8) or bytes[1]
        val km = rawVal / 10.0
        return if (km in 0.0..600.0) km else null
    }

    /** Reference HV voltage from Neta V 220113 (0x0E23 = 3619 -> 361.9V). Note: cluster/VCU total V was 373.5V at 75% SOC. */
    fun parseCandidatePackVoltage(raw: String?): Double? {
        val bytes = parseUdsMode22Bytes(raw)
        if (bytes.size < 2) return null
        val rawVal = (bytes[0] shl 8) or bytes[1]
        val volts = rawVal / 10.0
        return if (volts in 200.0..500.0) volts else null
    }

    /** Candidate ECU/ambient temperature from Neta V 220106 (0x1D = 29°C). */
    fun parseCandidateTempC(raw: String?): Int? {
        val bytes = parseUdsMode22Bytes(raw)
        if (bytes.isEmpty()) return null
        val t = bytes[0]
        return if (t in -20..100) t else null
    }

    /** Verified on real Neta V (7E4 -> 7EA): 22F020 returns RTC timestamp (YY_hi YY_lo MM DD HH mm ss). */
    fun parseEcuClock(raw: String?): String? {
        val bytes = parseUdsMode22Bytes(raw)
        if (bytes.size < 7) return null
        val year = (bytes[0] shl 8) or bytes[1]
        val month = bytes[2]
        val day = bytes[3]
        val hour = bytes[4]
        val min = bytes[5]
        val sec = bytes[6]
        if (year !in 2020..2035 || month !in 1..12 || day !in 1..31) return null
        return String.format("%04d-%02d-%02d %02d:%02d:%02d", year, month, day, hour, min, sec)
    }

    /** Parses ASCII payload from multi-frame UDS DIDs (e.g. 22F180 SW version, 22F187 part number). */
    fun parseUdsAscii(raw: String?): String? {
        val bytes = parseUdsMode22Bytes(raw)
        if (bytes.isEmpty()) return null
        val text = bytes.filter { it in 0x20..0x7E }.map { it.toChar() }.joinToString("").trim()
        return text.ifEmpty { null }
    }
}

data class NetaVCusPidConfig(
    val name: String,
    val commandHex: String,
    val notes: String
)

/**
 * Verified read-only UDS Mode 22 PIDs discovered on real Thai-spec Neta V (ECU 7E4 -> 7EA).
 */
object NetaVPidProfile {
    val defaultReadOnlyProbes = listOf(
        NetaVCusPidConfig("12V Aux Voltage", "AT RV", "Standard ELM327 voltage reading"),
        NetaVCusPidConfig("Adapter Identity", "AT I", "Checks ELM327 chip / clone version"),
        NetaVCusPidConfig("HV Battery SOC %", "22F015", "Verified exact match (44% -> 43% -> 75%) on 7E4 -> 7EA"),
        NetaVCusPidConfig("Estimated Range (km)", "220114", "Verified exact match (raw/10: 180.2~179km, 297.0~296km)"),
        NetaVCusPidConfig("Reference HV Voltage", "220113", "0x0E23 -> 361.9V (flat curve; not VCU total 373.5V)"),
        NetaVCusPidConfig("Temp C (Candidate)", "220106", "0x1D -> 29°C (cross-check vs cluster)"),
        NetaVCusPidConfig("ECU Clock (RTC)", "22F020", "Verified exact RTC (YYYY-MM-DD HH:mm:ss)"),
        NetaVCusPidConfig("ECU Part Number", "22F187", "S11-2108010BA"),
        NetaVCusPidConfig("ECU SW Version", "22F180", "00.00.29")
    )
}
