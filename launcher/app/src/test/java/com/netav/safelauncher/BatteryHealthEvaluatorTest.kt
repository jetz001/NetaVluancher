package com.netav.safelauncher

import com.netav.safelauncher.data.HealthStatus
import com.netav.safelauncher.util.BatteryHealthEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryHealthEvaluatorTest {
    @Test
    fun evaluates12vAuxBatteryInStandbyAndReadyModes() {
        assertEquals(HealthStatus.NORMAL, BatteryHealthEvaluator.evaluateAux12v(12.6, false))
        assertEquals(HealthStatus.WATCH, BatteryHealthEvaluator.evaluateAux12v(12.1, false))
        assertEquals(HealthStatus.LOW, BatteryHealthEvaluator.evaluateAux12v(11.6, false))

        assertEquals(HealthStatus.NORMAL, BatteryHealthEvaluator.evaluateAux12v(14.1, true))
        assertEquals(HealthStatus.WATCH, BatteryHealthEvaluator.evaluateAux12v(13.0, true))
        assertEquals(HealthStatus.LOW, BatteryHealthEvaluator.evaluateAux12v(12.2, true))
    }

    @Test
    fun evaluatesCellsAndParsesCsvVoltages() {
        assertEquals(HealthStatus.NORMAL, BatteryHealthEvaluator.evaluateCell(3.290, 3.295))
        assertEquals(HealthStatus.WATCH, BatteryHealthEvaluator.evaluateCell(3.272, 3.295))
        assertEquals(HealthStatus.LOW, BatteryHealthEvaluator.evaluateCell(3.250, 3.295))
        assertEquals(HealthStatus.LOW, BatteryHealthEvaluator.evaluateCell(2.750, 2.750))

        val parsed = BatteryHealthEvaluator.parseCellVoltages("3.290, 3295; 3.288\n3301")
        assertEquals(4, parsed.size)
        assertEquals(3.295, parsed[1], 0.0001)
    }

    @Test
    fun sample112PackIncludesGreenYellowRedCells() {
        val sample = BatteryHealthEvaluator.createSample112Cells()
        assertEquals(112, sample.size)
        val summary = BatteryHealthEvaluator.summarizePack(sample, true)
        assertNotNull(summary)
        assertTrue(summary!!.normalCount > 100)
        assertTrue(summary.watchCount >= 1)
        assertTrue(summary.warningCount >= 1)
    }
}
