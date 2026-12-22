package com.netav.safelauncher.util

import com.netav.safelauncher.data.SafeLauncherPrefs
import com.netav.safelauncher.data.TripEfficiencyRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AnalysisPeriod(val labelThai: String) {
    DAILY("รายวัน"),
    MONTHLY("รายเดือน"),
    YEARLY("รายปี"),
    ALL("ทั้งหมด")
}

data class PeriodBucket(
    val key: String,
    val tripCount: Int,
    val distanceKm: Double,
    val energyKwh: Double,
    val energyCostBaht: Double,
    val maintCostBaht: Double
) {
    val totalCostBaht: Double get() = energyCostBaht + maintCostBaht
    val avgKmPerKwh: Double get() = if (energyKwh > 0.0) distanceKm / energyKwh else 0.0
    val kwhPer100Km: Double get() = if (distanceKm > 0.0 && energyKwh > 0.0) (energyKwh / distanceKm) * 100.0 else 0.0
    val bahtPerKm: Double get() = if (distanceKm > 0.0) energyCostBaht / distanceKm else 0.0
    val trueBahtPerKm: Double get() = if (distanceKm > 0.0) totalCostBaht / distanceKm else 0.0
}

data class AnalysisSummary(
    val period: AnalysisPeriod,
    val totalTrips: Int,
    val totalDistanceKm: Double,
    val totalEnergyKwh: Double,
    val totalEnergyCostBaht: Double,
    val totalMaintCostBaht: Double,
    val avgKmPerKwh: Double,
    val kwhPer100Km: Double,
    val avgBahtPerKm: Double,
    val estRange100Km: Double,
    val estRange80Km: Double,
    val estFuelSavedBaht: Double,
    val buckets: List<PeriodBucket>
)

object TripAnalyticsAggregator {

    private const val TYPICAL_GAS_BAHT_PER_KM = 3.20

    fun formatBucketKey(timestampMs: Long, period: AnalysisPeriod): String {
        val pattern = when (period) {
            AnalysisPeriod.DAILY -> "yyyy-MM-dd"
            AnalysisPeriod.MONTHLY -> "yyyy-MM"
            AnalysisPeriod.YEARLY -> "yyyy"
            AnalysisPeriod.ALL -> return "ทั้งหมด"
        }
        return SimpleDateFormat(pattern, Locale.US).format(Date(timestampMs))
    }

    fun summarize(
        trips: List<TripEfficiencyRecord>,
        maintLogs: List<SafeLauncherPrefs.MaintenanceLogEntry>,
        period: AnalysisPeriod,
        batteryCapacityKwh: Double = SafeLauncherPrefs.DEFAULT_BATTERY_CAPACITY_KWH
    ): AnalysisSummary {
        val tripByKey = mutableMapOf<String, MutableList<TripEfficiencyRecord>>()
        val maintByKey = mutableMapOf<String, Double>()

        trips.forEach { t ->
            val k = formatBucketKey(t.timestampMs, period)
            tripByKey.getOrPut(k) { mutableListOf() }.add(t)
        }
        maintLogs.forEach { m ->
            val k = formatBucketKey(m.timestampMs, period)
            maintByKey[k] = (maintByKey[k] ?: 0.0) + m.totalBaht.coerceAtLeast(0.0)
        }

        val allKeys = (tripByKey.keys + maintByKey.keys).sortedDescending()
        val buckets = allKeys.map { k ->
            val list = tripByKey[k].orEmpty()
            PeriodBucket(
                key = k,
                tripCount = list.size,
                distanceKm = list.sumOf { it.distanceKm.coerceAtLeast(0.0) },
                energyKwh = list.sumOf { it.energyUsedKwh.coerceAtLeast(0.0) },
                energyCostBaht = list.sumOf { it.totalCostBaht.coerceAtLeast(0.0) },
                maintCostBaht = maintByKey[k] ?: 0.0
            )
        }

        val totalDist = trips.sumOf { it.distanceKm.coerceAtLeast(0.0) }
        val totalEnergy = trips.sumOf { it.energyUsedKwh.coerceAtLeast(0.0) }
        val totalEnergyCost = trips.sumOf { it.totalCostBaht.coerceAtLeast(0.0) }
        val totalMaintCost = maintLogs.sumOf { it.totalBaht.coerceAtLeast(0.0) }
        val avgEff = if (totalEnergy > 0.0) totalDist / totalEnergy else 0.0
        val kwhPer100 = if (totalDist > 0.0 && totalEnergy > 0.0) (totalEnergy / totalDist) * 100.0 else 0.0
        val avgBahtKm = if (totalDist > 0.0) totalEnergyCost / totalDist else 0.0
        val est100 = if (avgEff > 0.0) avgEff * batteryCapacityKwh else 0.0
        val est80 = est100 * 0.8
        val fuelSaved = if (totalDist > 0.0) (totalDist * TYPICAL_GAS_BAHT_PER_KM) - totalEnergyCost else 0.0

        return AnalysisSummary(
            period = period,
            totalTrips = trips.size,
            totalDistanceKm = totalDist,
            totalEnergyKwh = totalEnergy,
            totalEnergyCostBaht = totalEnergyCost,
            totalMaintCostBaht = totalMaintCost,
            avgKmPerKwh = avgEff,
            kwhPer100Km = kwhPer100,
            avgBahtPerKm = avgBahtKm,
            estRange100Km = est100,
            estRange80Km = est80,
            estFuelSavedBaht = fuelSaved,
            buckets = buckets
        )
    }
}
