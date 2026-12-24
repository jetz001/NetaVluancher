package com.netav.safelauncher.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.netav.safelauncher.util.CrashLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local SQLite database for unlimited-history EV analytics (replaces 50-row SharedPreferences caps).
 * Structured time-series tables (zero Vector/Embedding needed — SQL SUM/AVG/GROUP BY is exact & fast).
 */
class NetaVDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val appContext = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS trips (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER NOT NULL,
                source TEXT NOT NULL DEFAULT 'manual',
                label TEXT NOT NULL DEFAULT 'ทริป',
                soc_start REAL NOT NULL,
                soc_end REAL NOT NULL,
                distance_km REAL NOT NULL,
                battery_cap_kwh REAL NOT NULL,
                tariff_id TEXT NOT NULL,
                baht_per_kwh REAL NOT NULL,
                energy_kwh REAL NOT NULL,
                cost_baht REAL NOT NULL,
                avg_speed_kmh REAL DEFAULT 0,
                max_speed_kmh REAL DEFAULT 0,
                auto_closed INTEGER NOT NULL DEFAULT 0,
                is_sample INTEGER NOT NULL DEFAULT 0,
                note TEXT DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_trips_ended ON trips(ended_at DESC)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS charging_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER NOT NULL,
                charger_type TEXT NOT NULL,
                soc_start REAL NOT NULL,
                soc_end REAL NOT NULL,
                kwh_added REAL NOT NULL,
                baht_per_kwh REAL NOT NULL,
                cost_baht REAL NOT NULL,
                is_full_100_balance INTEGER NOT NULL DEFAULT 0,
                note TEXT DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_charging_ended ON charging_sessions(ended_at DESC)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS battery_health_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                source TEXT NOT NULL DEFAULT 'manual',
                aux_12v_v REAL,
                is_ready_or_charging INTEGER NOT NULL DEFAULT 0,
                hv_soh_pct REAL,
                hv_pack_v REAL,
                hv_temp_max_c REAL,
                cell_min_v REAL,
                cell_max_v REAL,
                cell_avg_v REAL,
                delta_mv INTEGER,
                worst_cell_no INTEGER,
                bcu_latency_ms INTEGER,
                cells_json TEXT,
                is_sample INTEGER NOT NULL DEFAULT 0,
                note TEXT DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_battery_ts ON battery_health_logs(ts DESC)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS maintenance_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                category TEXT NOT NULL DEFAULT 'general',
                odometer_km REAL,
                cost_baht REAL NOT NULL DEFAULT 0,
                shop_or_diy TEXT DEFAULT '',
                summary TEXT NOT NULL,
                note TEXT DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_maint_ts ON maintenance_logs(ts DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun insertTrip(
        record: TripEfficiencyRecord,
        startedAtMs: Long = record.timestampMs,
        source: String = "manual",
        avgSpeedKmh: Double = 0.0,
        maxSpeedKmh: Double = 0.0,
        autoClosed: Boolean = false,
        isSample: Boolean = false,
        note: String = ""
    ): Long {
        val values = ContentValues().apply {
            put("started_at", startedAtMs)
            put("ended_at", record.timestampMs)
            put("source", source)
            put("label", record.label)
            put("soc_start", record.socStartPercent)
            put("soc_end", record.socEndPercent)
            put("distance_km", record.distanceKm)
            put("battery_cap_kwh", record.batteryCapacityKwh)
            put("tariff_id", record.tariffId)
            put("baht_per_kwh", record.bahtPerKwh)
            put("energy_kwh", record.energyUsedKwh)
            put("cost_baht", record.totalCostBaht)
            put("avg_speed_kmh", avgSpeedKmh)
            put("max_speed_kmh", maxSpeedKmh)
            put("auto_closed", if (autoClosed) 1 else 0)
            put("is_sample", if (isSample) 1 else 0)
            put("note", note)
        }
        return writableDatabase.insert("trips", null, values)
    }

    fun getAllTrips(includeSamples: Boolean = false): List<TripEfficiencyRecord> {
        val where = if (includeSamples) null else "is_sample = 0"
        val list = mutableListOf<TripEfficiencyRecord>()
        readableDatabase.query(
            "trips",
            null,
            where,
            null,
            null,
            null,
            "ended_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    TripEfficiencyRecord(
                        timestampMs = c.getLong(c.getColumnIndexOrThrow("ended_at")),
                        label = c.getString(c.getColumnIndexOrThrow("label")),
                        socStartPercent = c.getDouble(c.getColumnIndexOrThrow("soc_start")),
                        socEndPercent = c.getDouble(c.getColumnIndexOrThrow("soc_end")),
                        distanceKm = c.getDouble(c.getColumnIndexOrThrow("distance_km")),
                        batteryCapacityKwh = c.getDouble(c.getColumnIndexOrThrow("battery_cap_kwh")),
                        tariffId = c.getString(c.getColumnIndexOrThrow("tariff_id")),
                        bahtPerKwh = c.getDouble(c.getColumnIndexOrThrow("baht_per_kwh"))
                    )
                )
            }
        }
        return list
    }

    fun insertChargingSession(
        startedAtMs: Long,
        endedAtMs: Long,
        chargerType: String,
        socStart: Double,
        socEnd: Double,
        kwhAdded: Double,
        bahtPerKwh: Double,
        isFull100Balance: Boolean = socEnd >= 99.5,
        note: String = ""
    ): Long {
        val values = ContentValues().apply {
            put("started_at", startedAtMs)
            put("ended_at", endedAtMs)
            put("charger_type", chargerType)
            put("soc_start", socStart)
            put("soc_end", socEnd)
            put("kwh_added", kwhAdded)
            put("baht_per_kwh", bahtPerKwh)
            put("cost_baht", kwhAdded * bahtPerKwh)
            put("is_full_100_balance", if (isFull100Balance) 1 else 0)
            put("note", note)
        }
        return writableDatabase.insert("charging_sessions", null, values)
    }

    fun insertBatteryHealth(
        record: BatteryHealthRecord,
        source: String = "manual",
        cellsJson: String? = null,
        isSample: Boolean = false,
        hvPackVoltage: Double? = null
    ): Long {
        val values = ContentValues().apply {
            put("ts", record.timestampMs)
            put("source", source)
            if (record.aux12vVoltage != null) put("aux_12v_v", record.aux12vVoltage) else putNull("aux_12v_v")
            put("is_ready_or_charging", if (record.isReadyOrCharging) 1 else 0)
            if (record.hvSohPercent != null) put("hv_soh_pct", record.hvSohPercent) else putNull("hv_soh_pct")
            if (hvPackVoltage != null) put("hv_pack_v", hvPackVoltage) else putNull("hv_pack_v")
            if (record.hvDeltaMv != null) put("delta_mv", record.hvDeltaMv) else putNull("delta_mv")
            if (record.hvTempC != null) put("hv_temp_max_c", record.hvTempC) else putNull("hv_temp_max_c")
            if (record.bcuLatencyMs != null) put("bcu_latency_ms", record.bcuLatencyMs) else putNull("bcu_latency_ms")
            if (cellsJson != null) put("cells_json", cellsJson) else putNull("cells_json")
            put("is_sample", if (isSample) 1 else 0)
            put("note", record.notes)
        }
        return writableDatabase.insert("battery_health_logs", null, values)
    }

    fun insertMaintenanceLog(
        entry: SafeLauncherPrefs.MaintenanceLogEntry,
        category: String = "general",
        odometerKm: Double? = null
    ): Long {
        val values = ContentValues().apply {
            put("ts", entry.timestampMs)
            put("category", category)
            if (odometerKm != null) put("odometer_km", odometerKm) else putNull("odometer_km")
            put("cost_baht", entry.totalBaht)
            put("shop_or_diy", entry.shopOrDiy)
            put("summary", entry.summary)
            put("note", entry.note)
        }
        return writableDatabase.insert("maintenance_logs", null, values)
    }

    /**
     * One-time safe migration from legacy SharedPreferences JSON lists into SQLite.
     * Leaves SharedPreferences untouched as backup until verified.
     */
    fun migrateFromPrefsIfEmpty(prefs: SafeLauncherPrefs): Int {
        var migrated = 0
        try {
            if (countRows("trips") == 0) {
                prefs.getTripRecords().reversed().forEach {
                    insertTrip(it, source = "migrated_prefs")
                    migrated++
                }
            }
            if (countRows("battery_health_logs") == 0) {
                prefs.getBatteryHealthRecords().reversed().forEach {
                    insertBatteryHealth(it, source = "migrated_prefs")
                    migrated++
                }
            }
            if (countRows("maintenance_logs") == 0) {
                prefs.getMaintenanceLogs().reversed().forEach {
                    insertMaintenanceLog(it)
                    migrated++
                }
            }
            if (migrated > 0) {
                CrashLogger.info(appContext, "Migrated $migrated legacy records into SQLite")
            }
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "SQLite migration failed", e)
        }
        return migrated
    }

    fun countRows(table: String): Int {
        val allowed = setOf("trips", "charging_sessions", "battery_health_logs", "maintenance_logs")
        require(table in allowed) { "Disallowed table: $table" }
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun exportTripsCsv(): File {
        val outFile = File(appContext.filesDir, "netav_trips_export.csv")
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder("ended_at,source,soc_start,soc_end,distance_km,energy_kwh,baht_per_kwh,cost_baht,auto_closed\n")
        readableDatabase.query("trips", null, "is_sample = 0", null, null, null, "ended_at DESC").use { c ->
            while (c.moveToNext()) {
                val ts = fmt.format(Date(c.getLong(c.getColumnIndexOrThrow("ended_at"))))
                sb.append(ts).append(',')
                    .append(c.getString(c.getColumnIndexOrThrow("source"))).append(',')
                    .append(c.getDouble(c.getColumnIndexOrThrow("soc_start"))).append(',')
                    .append(c.getDouble(c.getColumnIndexOrThrow("soc_end"))).append(',')
                    .append(c.getDouble(c.getColumnIndexOrThrow("distance_km"))).append(',')
                    .append(c.getDouble(c.getColumnIndexOrThrow("energy_kwh"))).append(',')
                    .append(c.getDouble(c.getColumnIndexOrThrow("baht_per_kwh"))).append(',')
                    .append(c.getDouble(c.getColumnIndexOrThrow("cost_baht"))).append(',')
                    .append(c.getInt(c.getColumnIndexOrThrow("auto_closed")))
                    .append('\n')
            }
        }
        outFile.writeText(sb.toString(), Charsets.UTF_8)
        return outFile
    }

    companion object {
        const val DB_NAME = "netav_launcher.db"
        const val DB_VERSION = 1
    }
}
