package com.netav.safelauncher

import com.netav.safelauncher.data.SafeLauncherPrefs
import com.netav.safelauncher.data.TripEfficiencyRecord
import com.netav.safelauncher.util.AnalysisPeriod
import com.netav.safelauncher.util.TripAnalyticsAggregator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripAnalyticsAggregatorTest {

    @Test
    fun aggregatesByDayMonthYearAndIncludesMaintenance() {
        val t1 = TripEfficiencyRecord(
            timestampMs = 1_766_361_600_000L, // 2025-12-22
            label = "Work",
            socStartPercent = 80.0,
            socEndPercent = 70.0,
            distanceKm = 30.0,
            batteryCapacityKwh = 38.5,
            tariffId = "home",
            bahtPerKwh = 4.5
        )
        val t2 = TripEfficiencyRecord(
            timestampMs = 1_766_448_000_000L, // 2025-12-23
            label = "Home",
            socStartPercent = 70.0,
            socEndPercent = 50.0,
            distanceKm = 50.0,
            batteryCapacityKwh = 38.5,
            tariffId = "home",
            bahtPerKwh = 4.5
        )
        val m1 = SafeLauncherPrefs.MaintenanceLogEntry(
            timestampMs = 1_766_448_000_000L,
            summary = "ล้างแอร์",
            totalBaht = 500.0,
            shopOrDiy = "DIY",
            note = ""
        )

        val daily = TripAnalyticsAggregator.summarize(listOf(t1, t2), listOf(m1), AnalysisPeriod.DAILY)
        assertEquals(2, daily.buckets.size)
        assertEquals(80.0, daily.totalDistanceKm, 0.01)
        assertEquals(500.0, daily.totalMaintCostBaht, 0.01)
        assertTrue(daily.avgKmPerKwh > 0.0)
        assertTrue(daily.estRange100Km > daily.estRange80Km)

        val monthly = TripAnalyticsAggregator.summarize(listOf(t1, t2), listOf(m1), AnalysisPeriod.MONTHLY)
        assertEquals(1, monthly.buckets.size)
        assertEquals(2, monthly.buckets[0].tripCount)

        val yearly = TripAnalyticsAggregator.summarize(listOf(t1, t2), listOf(m1), AnalysisPeriod.YEARLY)
        assertEquals(1, yearly.buckets.size)
    }
}
