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
            val allowedAt = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATH1", "ATSP0", "ATSP6", "ATRV", "ATI", "ATDP")
            return allowedAt.contains(cmd)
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
     * Example: "62 F1 90 03 E8" -> listOf(0x03, 0xE8).
     */
    fun parseUdsMode22Bytes(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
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
}

data class NetaVCusPidConfig(
    val name: String,
    val commandHex: String,
    val notes: String
)

/**
 * Placeholder profile table for Neta V custom UDS Mode 22 PIDs.
 * Populate with verified read-only DIDs captured from your own vehicle / Car Scanner logs.
 */
object NetaVPidProfile {
    val defaultReadOnlyProbes = listOf(
        NetaVCusPidConfig("12V Aux Voltage", "AT RV", "Standard ELM327 voltage reading"),
        NetaVCusPidConfig("Adapter Identity", "AT I", "Checks ELM327 chip / clone version")
    )
}
