package com.netav.safelauncher.util

import com.netav.safelauncher.data.EfficiencyUnit
import com.netav.safelauncher.data.ElectricityTariff
import com.netav.safelauncher.data.TripEfficiencyRecord
import java.util.Locale

object EfficiencyCalculator {

    fun resolveTariffRate(tariffId: String, customBahtPerKwh: Double): Double {
        if (tariffId == "custom") return customBahtPerKwh.coerceIn(0.1, 30.0)
        return ElectricityTariff.DEFAULT_PRESETS
            .firstOrNull { it.id == tariffId }
            ?.bahtPerKwh ?: 4.50
    }

    fun formatValue(record: TripEfficiencyRecord, unit: EfficiencyUnit): String {
        val value = when (unit) {
            EfficiencyUnit.KM_PER_KWH -> record.kmPerKwh
            EfficiencyUnit.KWH_PER_KM -> record.kwhPerKm
            EfficiencyUnit.KWH_PER_100KM -> record.kwhPer100Km
            EfficiencyUnit.WH_PER_KM -> record.whPerKm
        }
        val pattern = when (unit) {
            EfficiencyUnit.KWH_PER_KM -> "%.3f"
            EfficiencyUnit.WH_PER_KM -> "%.0f"
            else -> "%.2f"
        }
        return "${String.format(Locale.US, pattern, value)} ${unit.unitSuffix}"
    }

    fun averageKmPerKwh(records: List<TripEfficiencyRecord>): Double {
        val totalDistance = records.sumOf { it.distanceKm.coerceAtLeast(0.0) }
        val totalEnergy = records.sumOf { it.energyUsedKwh.coerceAtLeast(0.0) }
        return if (totalEnergy > 0.0) totalDistance / totalEnergy else 0.0
    }

    fun averageBahtPerKm(records: List<TripEfficiencyRecord>): Double {
        val totalDistance = records.sumOf { it.distanceKm.coerceAtLeast(0.0) }
        val totalCost = records.sumOf { it.totalCostBaht.coerceAtLeast(0.0) }
        return if (totalDistance > 0.0) totalCost / totalDistance else 0.0
    }

    fun validateInput(socStart: Double, socEnd: Double, distanceKm: Double): String? {
        if (socStart < 0.0 || socStart > 100.0 || socEnd < 0.0 || socEnd > 100.0) {
            return "แบตเตอรี่ % ต้องอยู่ระหว่าง 0–100"
        }
        if (socStart <= socEnd) {
            return "แบตเริ่มต้นต้องมากกว่าแบตปลายทาง"
        }
        if (distanceKm <= 0.0) {
            return "ระยะทางต้องมากกว่า 0 กม."
        }
        return null
    }
}
