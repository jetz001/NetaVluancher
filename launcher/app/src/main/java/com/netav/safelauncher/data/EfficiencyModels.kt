package com.netav.safelauncher.data

enum class EfficiencyUnit(val label: String, val unitSuffix: String) {
    KM_PER_KWH("กม./kWh", "km/kWh"),
    KWH_PER_KM("kWh/กม.", "kWh/km"),
    KWH_PER_100KM("kWh/100 กม.", "kWh/100km"),
    WH_PER_KM("Wh/กม.", "Wh/km")
}

data class ElectricityTariff(
    val id: String,
    val label: String,
    val bahtPerKwh: Double
) {
    companion object {
        val DEFAULT_PRESETS = listOf(
            ElectricityTariff("home", "บ้านปกติ", 4.50),
            ElectricityTariff("tou_offpeak", "TOU Off-Peak", 2.60),
            ElectricityTariff("dc_public", "ตู้ DC", 7.50),
            ElectricityTariff("custom", "กำหนดเอง", 4.00)
        )
    }
}

data class TripEfficiencyRecord(
    val timestampMs: Long,
    val label: String,
    val socStartPercent: Double,
    val socEndPercent: Double,
    val distanceKm: Double,
    val batteryCapacityKwh: Double,
    val tariffId: String,
    val bahtPerKwh: Double
) {
    val energyUsedKwh: Double
        get() = ((socStartPercent - socEndPercent).coerceAtLeast(0.0) / 100.0) * batteryCapacityKwh

    val kwhPerKm: Double
        get() = if (distanceKm > 0.0) energyUsedKwh / distanceKm else 0.0

    val kmPerKwh: Double
        get() = if (energyUsedKwh > 0.0) distanceKm / energyUsedKwh else 0.0

    val kwhPer100Km: Double
        get() = kwhPerKm * 100.0

    val whPerKm: Double
        get() = kwhPerKm * 1000.0

    val totalCostBaht: Double
        get() = energyUsedKwh * bahtPerKwh

    val bahtPerKm: Double
        get() = if (distanceKm > 0.0) totalCostBaht / distanceKm else 0.0
}
