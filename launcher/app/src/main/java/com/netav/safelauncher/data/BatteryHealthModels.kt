package com.netav.safelauncher.data

enum class HealthStatus {
    NORMAL,
    WATCH,
    LOW,
    UNKNOWN
}

data class BatteryHealthRecord(
    val timestampMs: Long,
    val aux12vVoltage: Double?,
    val isReadyOrCharging: Boolean,
    val hvSohPercent: Double?,
    val hvDeltaMv: Int?,
    val hvTempC: Double?,
    val bcuLatencyMs: Int?,
    val notes: String = ""
)

data class CellPackSummary(
    val cellCount: Int,
    val minV: Double,
    val maxV: Double,
    val avgV: Double,
    val deltaMv: Int,
    val normalCount: Int,
    val watchCount: Int,
    val warningCount: Int,
    val isSampleData: Boolean
)
