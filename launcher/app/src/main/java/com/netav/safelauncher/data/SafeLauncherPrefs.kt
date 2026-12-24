package com.netav.safelauncher.data

import android.content.Context
import android.content.SharedPreferences
import com.netav.safelauncher.util.BatteryHealthEvaluator
import com.netav.safelauncher.util.EfficiencyCalculator
import org.json.JSONArray
import org.json.JSONObject

class SafeLauncherPrefs(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val db: NetaVDatabaseHelper by lazy { NetaVDatabaseHelper(appContext) }

    var marginTopDp: Int
        get() = prefs.getInt(KEY_MARGIN_TOP, DEFAULT_MARGIN_TOP_DP).coerceIn(0, 240)
        set(value) = prefs.edit().putInt(KEY_MARGIN_TOP, value.coerceIn(0, 240)).apply()

    var marginBottomDp: Int
        get() = prefs.getInt(KEY_MARGIN_BOTTOM, DEFAULT_MARGIN_BOTTOM_DP).coerceIn(0, 280)
        set(value) = prefs.edit().putInt(KEY_MARGIN_BOTTOM, value.coerceIn(0, 280)).apply()

    var marginLeftDp: Int
        get() = prefs.getInt(KEY_MARGIN_LEFT, DEFAULT_MARGIN_SIDE_DP).coerceIn(0, 80)
        set(value) = prefs.edit().putInt(KEY_MARGIN_LEFT, value.coerceIn(0, 80)).apply()

    var marginRightDp: Int
        get() = prefs.getInt(KEY_MARGIN_RIGHT, DEFAULT_MARGIN_SIDE_DP).coerceIn(0, 80)
        set(value) = prefs.edit().putInt(KEY_MARGIN_RIGHT, value.coerceIn(0, 80)).apply()

    var gridColumns: Int
        get() = prefs.getInt(KEY_GRID_COLUMNS, DEFAULT_GRID_COLUMNS).coerceIn(3, 5)
        set(value) = prefs.edit().putInt(KEY_GRID_COLUMNS, value.coerceIn(3, 5)).apply()

    /** Extra software dimming 0..80% inside our window only (zero overlay permission needed). */
    var extraDimPercent: Int
        get() = clampDimPercent(prefs.getInt(KEY_EXTRA_DIM, 0))
        set(value) = prefs.edit().putInt(KEY_EXTRA_DIM, clampDimPercent(value)).apply()

    var pinnedPackages: Set<String>
        get() = prefs.getStringSet(KEY_PINNED, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_PINNED, value.toSet()).apply()

    var boundMapsPackage: String?
        get() = prefs.getString(KEY_BOUND_MAPS, null)
        set(value) = prefs.edit().putString(KEY_BOUND_MAPS, value).apply()

    var boundAaPackage: String?
        get() = prefs.getString(KEY_BOUND_AA, null)
        set(value) = prefs.edit().putString(KEY_BOUND_AA, value).apply()

    var boundCarPlayPackage: String?
        get() = prefs.getString(KEY_BOUND_CARPLAY, null)
        set(value) = prefs.edit().putString(KEY_BOUND_CARPLAY, value).apply()

    var boundCarSettingsPackage: String?
        get() = prefs.getString(KEY_BOUND_CAR_SETTINGS, null)
        set(value) = prefs.edit().putString(KEY_BOUND_CAR_SETTINGS, value).apply()

    var boundCarScannerPackage: String?
        get() = prefs.getString(KEY_BOUND_CAR_SCANNER, null)
        set(value) = prefs.edit().putString(KEY_BOUND_CAR_SCANNER, value).apply()

    var drivingModeApp1: String?
        get() = prefs.getString(KEY_DRIVE_APP_1, null)
        set(value) = prefs.edit().putString(KEY_DRIVE_APP_1, value).apply()

    var drivingModeApp2: String?
        get() = prefs.getString(KEY_DRIVE_APP_2, null)
        set(value) = prefs.edit().putString(KEY_DRIVE_APP_2, value).apply()

    var batteryCapacityKwh: Double
        get() = prefs.getFloat(KEY_BATTERY_CAPACITY, DEFAULT_BATTERY_CAPACITY_KWH.toFloat()).toDouble()
            .coerceIn(10.0, 150.0)
        set(value) = prefs.edit().putFloat(KEY_BATTERY_CAPACITY, value.coerceIn(10.0, 150.0).toFloat()).apply()

    var selectedTariffId: String
        get() = prefs.getString(KEY_TARIFF_ID, "home") ?: "home"
        set(value) = prefs.edit().putString(KEY_TARIFF_ID, value).apply()

    var customTariffBahtPerKwh: Double
        get() = prefs.getFloat(KEY_CUSTOM_TARIFF, 4.00f).toDouble().coerceIn(0.1, 30.0)
        set(value) = prefs.edit().putFloat(KEY_CUSTOM_TARIFF, value.coerceIn(0.1, 30.0).toFloat()).apply()

    var efficiencyUnit: EfficiencyUnit
        get() {
            val name = prefs.getString(KEY_EFF_UNIT, EfficiencyUnit.KM_PER_KWH.name)
            return EfficiencyUnit.values().firstOrNull { it.name == name } ?: EfficiencyUnit.KM_PER_KWH
        }
        set(value) = prefs.edit().putString(KEY_EFF_UNIT, value.name).apply()

    fun togglePinned(packageName: String): Boolean {
        val current = pinnedPackages.toMutableSet()
        val nowPinned = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        pinnedPackages = current
        return nowPinned
    }

    fun getTripRecords(): List<TripEfficiencyRecord> {
        val raw = prefs.getString(KEY_TRIP_RECORDS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        TripEfficiencyRecord(
                            timestampMs = o.optLong("ts"),
                            label = o.optString("label", "ทริป"),
                            socStartPercent = o.optDouble("socStart", 0.0),
                            socEndPercent = o.optDouble("socEnd", 0.0),
                            distanceKm = o.optDouble("distKm", 0.0),
                            batteryCapacityKwh = o.optDouble("capKwh", DEFAULT_BATTERY_CAPACITY_KWH),
                            tariffId = o.optString("tariffId", "home"),
                            bahtPerKwh = o.optDouble("bahtPerKwh", 4.50)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addTripRecord(record: TripEfficiencyRecord) {
        val updated = (listOf(record) + getTripRecords()).take(50)
        val arr = JSONArray()
        updated.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("ts", r.timestampMs)
                    put("label", r.label)
                    put("socStart", r.socStartPercent)
                    put("socEnd", r.socEndPercent)
                    put("distKm", r.distanceKm)
                    put("capKwh", r.batteryCapacityKwh)
                    put("tariffId", r.tariffId)
                    put("bahtPerKwh", r.bahtPerKwh)
                }
            )
        }
        prefs.edit().putString(KEY_TRIP_RECORDS, arr.toString()).apply()
        try {
            db.insertTrip(record)
        } catch (_: Exception) {
            // Keep UI non-blocking if DB write ever fails on low storage
        }
    }

    fun clearTripRecords() {
        prefs.edit().putString(KEY_TRIP_RECORDS, "[]").apply()
    }

    fun getBatteryHealthRecords(): List<BatteryHealthRecord> {
        val raw = prefs.getString(KEY_BATTERY_RECORDS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        BatteryHealthRecord(
                            timestampMs = o.optLong("ts"),
                            aux12vVoltage = if (o.has("v12") && !o.isNull("v12")) o.optDouble("v12") else null,
                            isReadyOrCharging = o.optBoolean("ready", false),
                            hvSohPercent = if (o.has("soh") && !o.isNull("soh")) o.optDouble("soh") else null,
                            hvDeltaMv = if (o.has("deltaMv") && !o.isNull("deltaMv")) o.optInt("deltaMv") else null,
                            hvTempC = if (o.has("tempC") && !o.isNull("tempC")) o.optDouble("tempC") else null,
                            bcuLatencyMs = if (o.has("bcuMs") && !o.isNull("bcuMs")) o.optInt("bcuMs") else null,
                            notes = o.optString("notes", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addBatteryHealthRecord(
        record: BatteryHealthRecord,
        source: String = "manual",
        hvPackVoltage: Double? = null
    ) {
        val updated = (listOf(record) + getBatteryHealthRecords()).take(50)
        val arr = JSONArray()
        updated.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("ts", r.timestampMs)
                    if (r.aux12vVoltage != null) put("v12", r.aux12vVoltage)
                    put("ready", r.isReadyOrCharging)
                    if (r.hvSohPercent != null) put("soh", r.hvSohPercent)
                    if (r.hvDeltaMv != null) put("deltaMv", r.hvDeltaMv)
                    if (r.hvTempC != null) put("tempC", r.hvTempC)
                    if (r.bcuLatencyMs != null) put("bcuMs", r.bcuLatencyMs)
                    put("notes", r.notes)
                }
            )
        }
        prefs.edit().putString(KEY_BATTERY_RECORDS, arr.toString()).apply()
        try {
            db.insertBatteryHealth(
                record = record,
                source = source,
                hvPackVoltage = hvPackVoltage
            )
        } catch (_: Exception) {
            // Keep UI non-blocking if DB write ever fails on low storage
        }
    }

    fun clearBatteryHealthRecords() {
        prefs.edit().putString(KEY_BATTERY_RECORDS, "[]").apply()
    }

    fun getCurrentTariffRate(): Double =
        EfficiencyCalculator.resolveTariffRate(selectedTariffId, customTariffBahtPerKwh)

    fun saveCellVoltages(cells: List<Double>, isSample: Boolean) {
        val arr = JSONArray()
        cells.forEach { arr.put(it) }
        prefs.edit()
            .putString(KEY_CELL_VOLTAGES, arr.toString())
            .putBoolean(KEY_CELL_IS_SAMPLE, isSample)
            .apply()
    }

    fun getSavedCellVoltages(): Pair<List<Double>, Boolean> {
        val raw = prefs.getString(KEY_CELL_VOLTAGES, null) ?: return Pair(emptyList(), false)
        val isSample = prefs.getBoolean(KEY_CELL_IS_SAMPLE, false)
        return try {
            val arr = JSONArray(raw)
            val list = buildList {
                for (i in 0 until arr.length()) {
                    add(arr.optDouble(i, 0.0))
                }
            }
            Pair(list, isSample)
        } catch (_: Exception) {
            Pair(emptyList(), false)
        }
    }

    fun clearCellVoltages() {
        prefs.edit().remove(KEY_CELL_VOLTAGES).putBoolean(KEY_CELL_IS_SAMPLE, false).apply()
    }

    /** Optional user-entered API / Harness settings (stored locally on device, never in Git). */
    var apiBaseUrl: String
        get() = prefs.getString(KEY_API_BASE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_BASE_URL, value.trim()).apply()

    var apiModel: String
        get() = prefs.getString(KEY_API_MODEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_MODEL, value.trim()).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    /** Opt-in wake-word setting (Phase 4 scaffold — default OFF for battery/RAM/privacy). */
    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, value).apply()

    var wakeWordPhrase: String
        get() = prefs.getString(KEY_WAKE_WORD_PHRASE, "เนต้าวี") ?: "เนต้าวี"
        set(value) = prefs.edit().putString(KEY_WAKE_WORD_PHRASE, value.trim().ifEmpty { "เนต้าวี" }).apply()

    /** Opt-in draggable translucent floating mic button over other apps (Default: OFF). */
    var floatingMicEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOATING_MIC_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_FLOATING_MIC_ENABLED, value).apply()

    var floatingMicX: Int
        get() = prefs.getInt(KEY_FLOATING_MIC_X, 24).coerceAtLeast(0)
        set(value) = prefs.edit().putInt(KEY_FLOATING_MIC_X, value.coerceAtLeast(0)).apply()

    var floatingMicY: Int
        get() = prefs.getInt(KEY_FLOATING_MIC_Y, 420).coerceAtLeast(0)
        set(value) = prefs.edit().putInt(KEY_FLOATING_MIC_Y, value.coerceAtLeast(0)).apply()

    /** Feature ON/OFF toggles exposed in App Settings. */
    var ttsReplyEnabled: Boolean
        get() = prefs.getBoolean(KEY_TTS_REPLY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_TTS_REPLY_ENABLED, value).apply()

    var weatherBadgeEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEATHER_BADGE_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_WEATHER_BADGE_ENABLED, value).apply()

    var monthlyCostEnabled: Boolean
        get() = prefs.getBoolean(KEY_MONTHLY_COST_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MONTHLY_COST_ENABLED, value).apply()

    var batteryAlertEnabled: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_ALERT_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_BATTERY_ALERT_ENABLED, value).apply()

    var chargeDimEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHARGE_DIM_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_CHARGE_DIM_ENABLED, value).apply()

    var rangeChargerEnabled: Boolean
        get() = prefs.getBoolean(KEY_RANGE_CHARGER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_RANGE_CHARGER_ENABLED, value).apply()

    /** Read-only rain -> headlight reminder (Default: ON, zero CAN/BCM writes). */
    var rainHeadlightAlertEnabled: Boolean
        get() = prefs.getBoolean(KEY_RAIN_HEADLIGHT_ALERT_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_RAIN_HEADLIGHT_ALERT_ENABLED, value).apply()

    var lastRainAlertMs: Long
        get() = prefs.getLong(KEY_LAST_RAIN_ALERT_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_RAIN_ALERT_MS, value).apply()

    /** Auto-start trip tracking when GPS fix arrives (Default: ON; quality filter drops < 0.3 km). */
    var autoTripEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_TRIP_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_TRIP_ENABLED, value).apply()

    /** Opt-in RAM-only LINE notification reader (Default: OFF for privacy). */
    var lineReaderEnabled: Boolean
        get() = prefs.getBoolean(KEY_LINE_READER_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_LINE_READER_ENABLED, value).apply()

    fun getMaintenanceLastDone(itemId: String): Long =
        prefs.getLong("maint_done_$itemId", 0L)

    fun getSavedPins(): List<SavedPin> {
        val raw = prefs.getString(KEY_SAVED_PINS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        SavedPin(
                            name = o.optString("name", "หมุด"),
                            latitude = o.optDouble("lat", 0.0),
                            longitude = o.optDouble("lon", 0.0),
                            isHome = o.optBoolean("isHome", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsertSavedPin(pin: SavedPin) {
        val existing = getSavedPins().filterNot {
            it.name.equals(pin.name, ignoreCase = true) || (pin.isHome && it.isHome)
        }
        val updated = (listOf(pin) + existing).take(30)
        val arr = JSONArray()
        updated.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("lat", p.latitude)
                    put("lon", p.longitude)
                    put("isHome", p.isHome)
                }
            )
        }
        prefs.edit().putString(KEY_SAVED_PINS, arr.toString()).apply()
    }

    fun findSavedPin(query: String): SavedPin? {
        val q = query.trim().lowercase()
        val pins = getSavedPins()
        if (q.contains("กลับบ้าน") || q.contains("บ้าน")) {
            pins.firstOrNull { it.isHome }?.let { return it }
        }
        return pins.firstOrNull { p ->
            val name = p.name.lowercase()
            name.isNotBlank() && (q.contains(name) || name.contains(q))
        }
    }

    data class SavedPin(
        val name: String,
        val latitude: Double,
        val longitude: Double,
        val isHome: Boolean = false
    )

    fun markMaintenanceDoneNow(itemId: String) {
        prefs.edit().putLong("maint_done_$itemId", System.currentTimeMillis()).apply()
    }

    fun getMaintenanceLogs(): List<MaintenanceLogEntry> {
        val raw = prefs.getString(KEY_MAINT_LOGS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        MaintenanceLogEntry(
                            timestampMs = o.optLong("ts"),
                            summary = o.optString("summary", ""),
                            totalBaht = o.optDouble("total", 0.0),
                            shopOrDiy = o.optString("shop", ""),
                            note = o.optString("note", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addMaintenanceLog(entry: MaintenanceLogEntry) {
        val updated = (listOf(entry) + getMaintenanceLogs()).take(40)
        val arr = JSONArray()
        updated.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("ts", e.timestampMs)
                    put("summary", e.summary)
                    put("total", e.totalBaht)
                    put("shop", e.shopOrDiy)
                    put("note", e.note)
                }
            )
        }
        prefs.edit().putString(KEY_MAINT_LOGS, arr.toString()).apply()
    }

    data class MaintenanceLogEntry(
        val timestampMs: Long,
        val summary: String,
        val totalBaht: Double,
        val shopOrDiy: String,
        val note: String
    )

    fun maskedApiKey(): String {
        val k = apiKey
        return when {
            k.isEmpty() -> "ยังไม่ตั้งค่า"
            k.length <= 6 -> "••••••"
            else -> "••••••${k.takeLast(4)}"
        }
    }

    companion object {
        const val PREFS_NAME = "netav_safe_launcher_prefs"
        const val DEFAULT_MARGIN_TOP_DP = 12
        const val DEFAULT_MARGIN_BOTTOM_DP = 12
        const val DEFAULT_MARGIN_SIDE_DP = 12
        const val DEFAULT_GRID_COLUMNS = 4
        const val DEFAULT_BATTERY_CAPACITY_KWH = 38.5
        const val MAX_EXTRA_DIM_PERCENT = 80

        private const val KEY_MARGIN_TOP = "margin_top_dp"
        private const val KEY_MARGIN_BOTTOM = "margin_bottom_dp"
        private const val KEY_MARGIN_LEFT = "margin_left_dp"
        private const val KEY_MARGIN_RIGHT = "margin_right_dp"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_EXTRA_DIM = "extra_dim_percent"
        private const val KEY_PINNED = "pinned_packages"
        private const val KEY_BOUND_MAPS = "bound_maps_pkg"
        private const val KEY_BOUND_AA = "bound_aa_pkg"
        private const val KEY_BOUND_CARPLAY = "bound_carplay_pkg"
        private const val KEY_BOUND_CAR_SETTINGS = "bound_car_settings_pkg"
        private const val KEY_BOUND_CAR_SCANNER = "bound_car_scanner_pkg"
        private const val KEY_DRIVE_APP_1 = "driving_mode_app1"
        private const val KEY_DRIVE_APP_2 = "driving_mode_app2"
        private const val KEY_BATTERY_CAPACITY = "battery_capacity_kwh"
        private const val KEY_TARIFF_ID = "selected_tariff_id"
        private const val KEY_CUSTOM_TARIFF = "custom_tariff_baht"
        private const val KEY_EFF_UNIT = "efficiency_unit"
        private const val KEY_TRIP_RECORDS = "trip_records_json"
        private const val KEY_BATTERY_RECORDS = "battery_records_json"
        private const val KEY_CELL_VOLTAGES = "hv_cell_voltages_json"
        private const val KEY_CELL_IS_SAMPLE = "hv_cell_is_sample"
        private const val KEY_API_BASE_URL = "user_api_base_url"
        private const val KEY_API_MODEL = "user_api_model"
        private const val KEY_API_KEY = "user_api_key"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WAKE_WORD_PHRASE = "wake_word_phrase"
        private const val KEY_FLOATING_MIC_ENABLED = "floating_mic_enabled"
        private const val KEY_FLOATING_MIC_X = "floating_mic_x"
        private const val KEY_FLOATING_MIC_Y = "floating_mic_y"
        private const val KEY_TTS_REPLY_ENABLED = "tts_reply_enabled"
        private const val KEY_WEATHER_BADGE_ENABLED = "weather_badge_enabled"
        private const val KEY_MONTHLY_COST_ENABLED = "monthly_cost_enabled"
        private const val KEY_BATTERY_ALERT_ENABLED = "battery_alert_enabled"
        private const val KEY_CHARGE_DIM_ENABLED = "charge_dim_enabled"
        private const val KEY_RANGE_CHARGER_ENABLED = "range_charger_enabled"
        private const val KEY_RAIN_HEADLIGHT_ALERT_ENABLED = "rain_headlight_alert_enabled"
        private const val KEY_LAST_RAIN_ALERT_MS = "last_rain_alert_ms"
        private const val KEY_LINE_READER_ENABLED = "line_reader_enabled"
        private const val KEY_AUTO_TRIP_ENABLED = "auto_trip_enabled"
        private const val KEY_MAINT_LOGS = "maint_expense_logs_json"
        private const val KEY_SAVED_PINS = "saved_pins_json"

        fun clampDimPercent(percent: Int): Int = percent.coerceIn(0, MAX_EXTRA_DIM_PERCENT)

        fun dimPercentToAlpha(percent: Int): Float = clampDimPercent(percent) / 100f
    }
}
