package com.netav.safelauncher

import com.netav.safelauncher.data.EfficiencyUnit
import com.netav.safelauncher.data.TripEfficiencyRecord
import com.netav.safelauncher.util.EfficiencyCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EfficiencyCalculatorTest {
    @Test
    fun calculatesEnergyEfficiencyAndCostAccurately() {
        val rec = TripEfficiencyRecord(
            timestampMs = 0L,
            label = "test",
            socStartPercent = 80.0,
            socEndPercent = 60.0,
            distanceKm = 50.0,
            batteryCapacityKwh = 38.5,
            tariffId = "tou_offpeak",
            bahtPerKwh = 2.60
        )
        // 20% of 38.5 kWh = 7.7 kWh
        assertEquals(7.7, rec.energyUsedKwh, 0.001)
        assertEquals(0.154, rec.kwhPerKm, 0.001)
        assertEquals(6.493, rec.kmPerKwh, 0.01)
        assertEquals(154.0, rec.whPerKm, 0.1)
        assertEquals(20.02, rec.totalCostBaht, 0.01)
        assertEquals(0.4004, rec.bahtPerKm, 0.001)
        assertEquals("6.49 km/kWh", EfficiencyCalculator.formatValue(rec, EfficiencyUnit.KM_PER_KWH))
    }

    @Test
    fun validatesInvalidInputs() {
        assertNull(EfficiencyCalculator.validateInput(90.0, 70.0, 50.0))
        assertNotNull(EfficiencyCalculator.validateInput(50.0, 60.0, 50.0))
        assertNotNull(EfficiencyCalculator.validateInput(80.0, 60.0, 0.0))
        assertNotNull(EfficiencyCalculator.validateInput(120.0, 60.0, 20.0))
    }
}
