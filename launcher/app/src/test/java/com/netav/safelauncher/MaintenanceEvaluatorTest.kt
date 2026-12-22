package com.netav.safelauncher

import com.netav.safelauncher.data.HealthStatus
import com.netav.safelauncher.data.MaintenanceEvaluator
import com.netav.safelauncher.data.MaintenanceItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MaintenanceEvaluatorTest {
    @Test
    fun calculatesDaysRemainingAndStatusCorrectly() {
        val now = 1_000_000_000_000L
        val unset = MaintenanceItem("a", "test", 30, 0L)
        assertNull(MaintenanceEvaluator.daysRemaining(unset, now))
        assertEquals(HealthStatus.UNKNOWN, MaintenanceEvaluator.evaluateStatus(null))

        val okItem = MaintenanceItem("b", "ok", 30, now - 10 * MaintenanceEvaluator.DAY_MS)
        assertEquals(20, MaintenanceEvaluator.daysRemaining(okItem, now))
        assertEquals(HealthStatus.NORMAL, MaintenanceEvaluator.evaluateStatus(20))

        val watchItem = MaintenanceItem("c", "watch", 21, now - 17 * MaintenanceEvaluator.DAY_MS)
        assertEquals(4, MaintenanceEvaluator.daysRemaining(watchItem, now))
        assertEquals(HealthStatus.WATCH, MaintenanceEvaluator.evaluateStatus(4))

        val dueItem = MaintenanceItem("d", "due", 21, now - 25 * MaintenanceEvaluator.DAY_MS)
        assertEquals(-4, MaintenanceEvaluator.daysRemaining(dueItem, now))
        assertEquals(HealthStatus.LOW, MaintenanceEvaluator.evaluateStatus(-4))
    }
}
