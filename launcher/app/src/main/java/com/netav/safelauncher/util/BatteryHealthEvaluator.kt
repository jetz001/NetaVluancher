package com.netav.safelauncher.util

import com.netav.safelauncher.data.CellPackSummary
import com.netav.safelauncher.data.HealthStatus
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

object BatteryHealthEvaluator {

    const val NETA_V_CELL_COUNT = 112
    const val CELL_WATCH_DELTA_MV = 15
    const val CELL_WARN_DELTA_MV = 30
    const val LFP_MIN_NORMAL_V = 3.00
    const val LFP_MAX_NORMAL_V = 3.55
    const val LFP_MIN_SAFE_V = 2.80
    const val LFP_MAX_SAFE_V = 3.65

    fun evaluateAux12v(voltage: Double?, isReadyOrCharging: Boolean): HealthStatus {
        if (voltage == null) return HealthStatus.UNKNOWN
        return if (isReadyOrCharging) {
            when {
                voltage in 13.2..14.8 -> HealthStatus.NORMAL
                voltage in 12.8..13.19 || voltage in 14.81..15.1 -> HealthStatus.WATCH
                else -> HealthStatus.LOW
            }
        } else {
            when {
                voltage >= 12.4 -> HealthStatus.NORMAL
                voltage >= 11.9 -> HealthStatus.WATCH
                else -> HealthStatus.LOW
            }
        }
    }

    fun evaluateHvSoh(sohPercent: Double?): HealthStatus {
        if (sohPercent == null) return HealthStatus.UNKNOWN
        return when {
            sohPercent >= 90.0 -> HealthStatus.NORMAL
            sohPercent >= 80.0 -> HealthStatus.WATCH
            else -> HealthStatus.LOW
        }
    }

    fun evaluateDeltaMv(deltaMv: Int?): HealthStatus {
        if (deltaMv == null) return HealthStatus.UNKNOWN
        return when {
            deltaMv <= CELL_WATCH_DELTA_MV -> HealthStatus.NORMAL
            deltaMv <= CELL_WARN_DELTA_MV -> HealthStatus.WATCH
            else -> HealthStatus.LOW
        }
    }

    fun evaluateBcuLatency(latencyMs: Int?): HealthStatus {
        if (latencyMs == null) return HealthStatus.UNKNOWN
        return when {
            latencyMs <= 120 -> HealthStatus.NORMAL
            latencyMs <= 300 -> HealthStatus.WATCH
            else -> HealthStatus.LOW
        }
    }

    fun evaluateCell(voltage: Double, packAvgV: Double): HealthStatus {
        if (voltage < LFP_MIN_SAFE_V || voltage > LFP_MAX_SAFE_V) return HealthStatus.LOW
        val diffMv = abs((voltage - packAvgV) * 1000.0)
        return when {
            diffMv > CELL_WARN_DELTA_MV -> HealthStatus.LOW
            diffMv > CELL_WATCH_DELTA_MV || voltage < LFP_MIN_NORMAL_V || voltage > LFP_MAX_NORMAL_V -> HealthStatus.WATCH
            else -> HealthStatus.NORMAL
        }
    }

    fun summarizePack(cells: List<Double>, isSampleData: Boolean): CellPackSummary? {
        if (cells.isEmpty()) return null
        val minV = cells.minOrNull() ?: return null
        val maxV = cells.maxOrNull() ?: return null
        val avgV = cells.average()
        val deltaMv = ((maxV - minV) * 1000.0).roundToInt()
        var normal = 0
        var watch = 0
        var warn = 0
        cells.forEach { v ->
            when (evaluateCell(v, avgV)) {
                HealthStatus.NORMAL -> normal++
                HealthStatus.WATCH -> watch++
                HealthStatus.LOW -> warn++
                HealthStatus.UNKNOWN -> Unit
            }
        }
        return CellPackSummary(
            cellCount = cells.size,
            minV = minV,
            maxV = maxV,
            avgV = avgV,
            deltaMv = deltaMv,
            normalCount = normal,
            watchCount = watch,
            warningCount = warn,
            isSampleData = isSampleData
        )
    }

    /** Parses comma/space/newline-separated voltages (V or mV auto-detected). */
    fun parseCellVoltages(raw: String): List<Double> {
        val tokens = raw.split(',', ';', '\n', '\r', '\t', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val values = mutableListOf<Double>()
        for (token in tokens) {
            val v = token.toDoubleOrNull() ?: continue
            val normalized = when {
                v in 1.5..4.5 -> v
                v in 1500.0..4500.0 -> v / 1000.0
                else -> continue
            }
            values.add(normalized)
        }
        return values
    }

    /** Generates clearly-labeled sample 112-cell LFP pack for UI preview only. */
    fun createSample112Cells(): List<Double> {
        return List(NETA_V_CELL_COUNT) { idx ->
            val base = 3.290 + sin(idx * 0.45) * 0.008
            when (idx) {
                23 -> base - 0.022 // watch cell (yellow)
                67 -> base + 0.020 // watch cell (yellow)
                94 -> base - 0.044 // warning cell (red)
                else -> base
            }
        }
    }

    fun statusLabelThai(status: HealthStatus): String = when (status) {
        HealthStatus.NORMAL -> "ปกติ"
        HealthStatus.WATCH -> "เฝ้าระวัง"
        HealthStatus.LOW -> "ผิดปกติ/ต่ำ"
        HealthStatus.UNKNOWN -> "ยังไม่ระบุ"
    }
}
