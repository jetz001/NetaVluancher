package com.netav.safelauncher.data

data class MaintenanceItem(
    val id: String,
    val title: String,
    val intervalDays: Int,
    val lastDoneMs: Long = 0L
)

object MaintenanceEvaluator {
    const val DAY_MS = 86_400_000L

    val DEFAULT_ITEMS = listOf(
        MaintenanceItem("lfp_balance", "ชาร์จเต็ม 100% (Balance แบต LFP)", 21),
        MaintenanceItem("cabin_filter", "ไส้กรองแอร์ N95", 180),
        MaintenanceItem("tire_rotation", "สลับยาง / ตั้งศูนย์", 180),
        MaintenanceItem("coolant", "น้ำยาหล่อเย็นแบต/มอเตอร์", 365),
        MaintenanceItem("brake_fluid", "น้ำมันเบรก", 730),
        MaintenanceItem("tax_prb", "ต่อภาษี / พ.ร.บ. / ประกัน", 365)
    )

    fun daysRemaining(item: MaintenanceItem, nowMs: Long): Int? {
        if (item.lastDoneMs <= 0L) return null
        val nextDueMs = item.lastDoneMs + (item.intervalDays * DAY_MS)
        return ((nextDueMs - nowMs) / DAY_MS).toInt()
    }

    fun evaluateStatus(daysLeft: Int?): HealthStatus = when {
        daysLeft == null -> HealthStatus.UNKNOWN
        daysLeft <= 0 -> HealthStatus.LOW
        daysLeft <= 7 -> HealthStatus.WATCH
        else -> HealthStatus.NORMAL
    }
}
