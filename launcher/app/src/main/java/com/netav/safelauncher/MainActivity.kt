package com.netav.safelauncher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.netav.safelauncher.data.AppInfo
import com.netav.safelauncher.data.AppRepository
import com.netav.safelauncher.data.HealthStatus
import com.netav.safelauncher.data.SafeLauncherPrefs
import com.netav.safelauncher.ui.AppGridAdapter
import com.netav.safelauncher.ui.SafeDialogs
import com.netav.safelauncher.ui.SpeedArcGaugeView
import com.netav.safelauncher.util.BatteryHealthEvaluator
import com.netav.safelauncher.util.CrashLogger
import com.netav.safelauncher.util.GpsSnapshot
import com.netav.safelauncher.util.GpsSpeedHelper
import com.netav.safelauncher.util.McpHubClient
import com.netav.safelauncher.util.MediaControlHelper
import com.netav.safelauncher.util.VoiceAction
import com.netav.safelauncher.util.VoiceCommandRouter
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SafeLauncherPrefs
    private lateinit var repo: AppRepository
    private lateinit var gpsHelper: GpsSpeedHelper

    private lateinit var safeContainer: LinearLayout
    private lateinit var extraDimOverlay: View
    private lateinit var speedGauge: SpeedArcGaugeView
    private lateinit var statusPill: TextView
    private lateinit var txtMapsSub: TextView
    private lateinit var txtWifiSub: TextView
    private lateinit var txtAaSub: TextView
    private lateinit var txtCarPlaySub: TextView
    private lateinit var txtDimLabel: TextView
    private lateinit var txtBatterySummary: TextView
    private lateinit var pinnedHeader: TextView
    private lateinit var pinnedRecycler: RecyclerView
    private lateinit var allAppsRecycler: RecyclerView

    private lateinit var pinnedAdapter: AppGridAdapter
    private lateinit var allAppsAdapter: AppGridAdapter

    private var allApps: List<AppInfo> = emptyList()
    private var lastGpsSnapshot: GpsSnapshot = GpsSnapshot()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = SafeLauncherPrefs(this)
        repo = AppRepository(this)
        gpsHelper = GpsSpeedHelper(this)

        bindViews()
        setupLists()
        setupActions()
        applySafeMarginsAndGrid()
        applyExtraDim()
        refreshApps()
        refreshBatterySummary()
        refreshNetworkStatus()
    }

    override fun onStart() {
        super.onStart()
        gpsHelper.start { snap ->
            lastGpsSnapshot = snap
            runOnUiThread {
                speedGauge.update(snap.speedKmh, snap.overallStatus)
                refreshStatusPill()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNetworkStatus()
        refreshBatterySummary()
    }

    override fun onStop() {
        gpsHelper.stop()
        super.onStop()
    }

    private fun bindViews() {
        safeContainer = findViewById(R.id.safeContentContainer)
        extraDimOverlay = findViewById(R.id.extraDimOverlay)
        speedGauge = findViewById(R.id.speedGauge)
        statusPill = findViewById(R.id.statusPill)
        txtMapsSub = findViewById(R.id.txtMapsSub)
        txtWifiSub = findViewById(R.id.txtWifiSub)
        txtAaSub = findViewById(R.id.txtAaSub)
        txtCarPlaySub = findViewById(R.id.txtCarPlaySub)
        txtDimLabel = findViewById(R.id.txtDimLabel)
        txtBatterySummary = findViewById(R.id.txtBatterySummary)
        pinnedHeader = findViewById(R.id.pinnedHeader)
        pinnedRecycler = findViewById(R.id.pinnedRecycler)
        allAppsRecycler = findViewById(R.id.allAppsRecycler)
    }

    private fun setupLists() {
        pinnedAdapter = AppGridAdapter(
            onClick = { repo.safeLaunchPackage(this, it.packageName, "เปิดแอป ${it.label} ไม่ได้") },
            onLongClick = {
                prefs.togglePinned(it.packageName)
                Toast.makeText(this, "ถอนปักหมุด ${it.label}", Toast.LENGTH_SHORT).show()
                refreshPinnedSection()
            }
        )
        allAppsAdapter = AppGridAdapter(
            onClick = { repo.safeLaunchPackage(this, it.packageName, "เปิดแอป ${it.label} ไม่ได้") },
            onLongClick = {
                val nowPinned = prefs.togglePinned(it.packageName)
                val msg = if (nowPinned) "ปักหมุด ${it.label}" else "ถอนปักหมุด ${it.label}"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                refreshPinnedSection()
            }
        )

        // Disable item animations to prevent visual flicker on Neta V's GPU
        pinnedRecycler.itemAnimator = null
        allAppsRecycler.itemAnimator = null
        pinnedRecycler.adapter = pinnedAdapter
        allAppsRecycler.adapter = allAppsAdapter
    }

    private fun setupActions() {
        speedGauge.setOnClickListener {
            SafeDialogs.showGpsCheckDialog(this, gpsHelper, repo) {
                requestLocationPermissionIfNeeded()
            }
        }

        findViewById<View>(R.id.btnMaps).apply {
            setOnClickListener {
                val pkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
                repo.safeLaunchPackage(
                    this@MainActivity,
                    pkg,
                    "ยังไม่พบแอปแผนที่ (Google Maps / Waze / OsmAnd) — กดค้างเพื่อเลือกเอง"
                )
            }
            setOnLongClickListener {
                SafeDialogs.showAppPicker(this@MainActivity, "เลือกแอปแผนที่", allApps) {
                    prefs.boundMapsPackage = it.packageName
                    refreshHeroLabels()
                }
                true
            }
        }

        findViewById<View>(R.id.btnWifi).setOnClickListener {
            repo.safeOpenSettings(this, Settings.ACTION_WIFI_SETTINGS)
        }

        findViewById<View>(R.id.btnAndroidAuto).apply {
            setOnClickListener {
                val pkg = repo.detectAaPackage(prefs.boundAaPackage, allApps)
                repo.safeLaunchPackage(
                    this@MainActivity,
                    pkg,
                    "ยังไม่พบ open-headunit / HUR ในเครื่อง — กดค้างเพื่อเลือกแอป"
                )
            }
            setOnLongClickListener {
                SafeDialogs.showAppPicker(this@MainActivity, "เลือกแอป Android Auto", allApps) {
                    prefs.boundAaPackage = it.packageName
                    refreshHeroLabels()
                }
                true
            }
        }

        findViewById<View>(R.id.btnCarPlay).apply {
            setOnClickListener {
                val pkg = repo.detectCarPlayPackage(prefs.boundCarPlayPackage, allApps)
                repo.safeLaunchPackage(
                    this@MainActivity,
                    pkg,
                    "ยังไม่พบ AutoKit / Zlink / CarLink — กดค้างเพื่อเลือกแอป"
                )
            }
            setOnLongClickListener {
                SafeDialogs.showAppPicker(this@MainActivity, "เลือกแอป Apple CarPlay", allApps) {
                    prefs.boundCarPlayPackage = it.packageName
                    refreshHeroLabels()
                }
                true
            }
        }

        findViewById<View>(R.id.btnDrivingMode).apply {
            setOnClickListener {
                val p1 = prefs.drivingModeApp1 ?: repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
                repo.safeLaunchPackage(
                    this@MainActivity,
                    p1,
                    "ยังไม่ได้ตั้งค่าโหมดขับขี่ — กดค้างเพื่อเลือกแอป"
                )
            }
            setOnLongClickListener {
                SafeDialogs.showDrivingModeDialog(this@MainActivity, prefs, repo, allApps)
                true
            }
        }

        findViewById<View>(R.id.btnExtraDim).setOnClickListener {
            SafeDialogs.showExtraDimDialog(this, prefs) { applyExtraDim() }
        }

        findViewById<View>(R.id.btnEfficiency).setOnClickListener {
            SafeDialogs.showEfficiencyDialog(this, prefs)
        }

        findViewById<View>(R.id.btnSportRegen).apply {
            setOnClickListener {
                val pkg = repo.detectCarSettingsPackage(prefs.boundCarSettingsPackage, allApps)
                if (pkg != null) {
                    repo.safeLaunchPackage(this@MainActivity, pkg, "เปิดหน้าตั้งค่ารถไม่ได้")
                } else {
                    repo.safeOpenSettings(this@MainActivity, Settings.ACTION_SETTINGS)
                }
            }
            setOnLongClickListener {
                SafeDialogs.showAppPicker(this@MainActivity, "เลือกแอปตั้งค่ารถ (Sport/Regen)", allApps) {
                    prefs.boundCarSettingsPackage = it.packageName
                    Toast.makeText(this@MainActivity, "ผูกปุ่ม Sport/Regen กับ ${it.label}", Toast.LENGTH_SHORT).show()
                }
                true
            }
        }

        findViewById<View>(R.id.btnBatteryHealth).apply {
            setOnClickListener {
                SafeDialogs.showBatteryHealthDialog(this@MainActivity, prefs, repo, allApps) {
                    refreshBatterySummary()
                }
            }
            setOnLongClickListener {
                SafeDialogs.showMaintenanceDialog(this@MainActivity, prefs)
                true
            }
        }

        findViewById<View>(R.id.btnStockHome).setOnClickListener {
            repo.safeOpenStockHome(this)
        }

        findViewById<View>(R.id.btnMargins).setOnClickListener {
            SafeDialogs.showMarginsDialog(this, prefs) { applySafeMarginsAndGrid() }
        }

        findViewById<View>(R.id.btnLogs).setOnClickListener {
            SafeDialogs.showLogsDialog(this, prefs)
        }

        findViewById<View>(R.id.btnVoiceTalk).setOnClickListener {
            startVoiceInput()
        }
        findViewById<View>(R.id.btnMediaPrev).setOnClickListener {
            MediaControlHelper.sendPrevious(this)
        }
        findViewById<View>(R.id.btnMediaPlayPause).setOnClickListener {
            MediaControlHelper.sendPlayPause(this)
        }
        findViewById<View>(R.id.btnMediaNext).setOnClickListener {
            MediaControlHelper.sendNext(this)
        }
    }

    private fun applySafeMarginsAndGrid() {
        val d = resources.displayMetrics.density
        safeContainer.setPadding(
            (prefs.marginLeftDp * d).toInt(),
            (prefs.marginTopDp * d).toInt(),
            (prefs.marginRightDp * d).toInt(),
            (prefs.marginBottomDp * d).toInt()
        )
        pinnedRecycler.layoutManager = GridLayoutManager(this, prefs.gridColumns)
        allAppsRecycler.layoutManager = GridLayoutManager(this, prefs.gridColumns)
    }

    private fun applyExtraDim() {
        val pct = prefs.extraDimPercent
        extraDimOverlay.alpha = SafeLauncherPrefs.dimPercentToAlpha(pct)
        txtDimLabel.text = "หรี่แสง $pct%"
    }

    private fun refreshApps() {
        allApps = repo.loadLaunchableApps()
        allAppsAdapter.submitList(allApps)
        refreshPinnedSection()
        refreshHeroLabels()
    }

    private fun refreshPinnedSection() {
        val pinnedSet = prefs.pinnedPackages
        val pinned = allApps.filter { pinnedSet.contains(it.packageName) }
        if (pinned.isEmpty()) {
            pinnedHeader.visibility = View.GONE
            pinnedRecycler.visibility = View.GONE
        } else {
            pinnedHeader.visibility = View.VISIBLE
            pinnedRecycler.visibility = View.VISIBLE
            pinnedAdapter.submitList(pinned)
        }
    }

    private fun refreshHeroLabels() {
        val mapsPkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
        txtMapsSub.text = repo.getAppLabel(mapsPkg) ?: "กดค้างเพื่อเลือกแอป"

        val aaPkg = repo.detectAaPackage(prefs.boundAaPackage, allApps)
        txtAaSub.text = repo.getAppLabel(aaPkg) ?: "สำรองกรณีไม่มี GPS"

        val cpPkg = repo.detectCarPlayPackage(prefs.boundCarPlayPackage, allApps)
        txtCarPlaySub.text = repo.getAppLabel(cpPkg) ?: "AutoKit / Zlink"
    }

    private fun refreshNetworkStatus() {
        val online = repo.isNetworkConnected()
        txtWifiSub.text = if (online) "ออนไลน์ • พร้อมนำทาง" else "ออฟไลน์ • แตะตั้งค่า"
        refreshStatusPill()
    }

    private fun refreshStatusPill() {
        val net = if (repo.isNetworkConnected()) "Wi-Fi ON" else "Wi-Fi OFF"
        val gps = when (lastGpsSnapshot.overallStatus) {
            HealthStatus.NORMAL -> "GPS 🟢"
            HealthStatus.WATCH -> "GPS 🟡"
            HealthStatus.LOW -> "GPS 🔴"
            HealthStatus.UNKNOWN -> "GPS --"
        }
        statusPill.text = "$net  •  $gps"
    }

    private fun refreshBatterySummary() {
        val latest = prefs.getBatteryHealthRecords().firstOrNull()
        val (cells, isSample) = prefs.getSavedCellVoltages()
        val summary = BatteryHealthEvaluator.summarizePack(cells, isSample)
        txtBatterySummary.text = when {
            latest?.aux12vVoltage != null && summary != null -> String.format(
                Locale.US,
                "12V %.2fV • HV Δ%dmV%s",
                latest.aux12vVoltage,
                summary.deltaMv,
                if (isSample) " [ตัวอย่าง]" else ""
            )
            latest?.aux12vVoltage != null -> String.format(
                Locale.US,
                "12V %.2fV • %s",
                latest.aux12vVoltage,
                BatteryHealthEvaluator.statusLabelThai(
                    BatteryHealthEvaluator.evaluateAux12v(latest.aux12vVoltage, latest.isReadyOrCharging)
                )
            )
            summary != null -> String.format(
                Locale.US,
                "HV %d เซลล์ • Δ%dmV%s",
                summary.cellCount,
                summary.deltaMv,
                if (isSample) " [ตัวอย่าง]" else ""
            )
            else -> "สุขภาพแบต 12V / HV 112 เซลล์ & BCU"
        }
    }

    private fun requestLocationPermissionIfNeeded() {
        if (!gpsHelper.hasLocationPermission()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQ_LOCATION
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            CrashLogger.info(this, "Location permission result: granted=$granted")
            if (granted) {
                gpsHelper.stop()
                gpsHelper.start { snap ->
                    lastGpsSnapshot = snap
                    speedGauge.update(snap.speedKmh, snap.overallStatus)
                    refreshStatusPill()
                }
            }
        }
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "th-TH")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "พูดคำสั่ง เช่น แผนที่ / เช็คแบต / ค่าไฟ / หรี่แสง")
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_VOICE)
        } catch (e: Exception) {
            CrashLogger.warn(this, "Speech recognizer unavailable", e)
            showTextCommandDialog()
        }
    }

    private fun showTextCommandDialog() {
        val quickLabels = arrayOf(
            "เช็ครถทั้งหมด (MCP)",
            "เช็คสุขภาพแอป (MCP)",
            "สเปคจอ (MCP)",
            "เช็คจีพีเอส (MCP)",
            "พิมพ์คำสั่งเอง..."
        )
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("คำสั่งด่วน / MCP Hub")
            .setItems(quickLabels) { _, which ->
                when (which) {
                    0 -> sendToMcpHub("เช็ครถทั้งหมด")
                    1 -> sendToMcpHub("เช็คสุขภาพแอป")
                    2 -> sendToMcpHub("สเปคจอ")
                    3 -> sendToMcpHub("เช็คจีพีเอส")
                    4 -> {
                        val input = android.widget.EditText(this).apply {
                            hint = "เช่น แผนที่ / เช็คแบต / เช็ครถทั้งหมด"
                        }
                        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("พิมพ์คำสั่ง")
                            .setView(input)
                            .setPositiveButton("ส่ง") { _, _ ->
                                val txt = input.text?.toString()?.trim().orEmpty()
                                if (txt.isNotEmpty()) handleVoiceCommand(txt)
                            }
                            .setNegativeButton("ยกเลิก", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("ปิด", null)
            .show()
    }

    private fun sendToMcpHub(prompt: String) {
        if (prefs.apiBaseUrl.isBlank()) {
            Toast.makeText(this, "ยังไม่ได้ตั้งค่า MCP Endpoint (กด LOG → ตั้งค่า API Key)", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "กำลังส่งไป MCP Hub: \"$prompt\"", Toast.LENGTH_SHORT).show()
        McpHubClient.sendQuery(
            baseUrl = prefs.apiBaseUrl,
            apiKey = prefs.apiKey,
            model = prefs.apiModel,
            prompt = prompt
        ) { ok, reply ->
            runOnUiThread {
                CrashLogger.info(this, "MCP Hub ok=$ok")
                android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(if (ok) "คำตอบจาก MCP Hub" else "MCP Hub")
                    .setMessage(reply)
                    .setPositiveButton("ปิด", null)
                    .show()
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == Activity.RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            CrashLogger.info(this, "Voice transcript: $spoken")
            if (!spoken.isNullOrBlank()) {
                handleVoiceCommand(spoken)
            }
        }
    }

    private fun handleVoiceCommand(spoken: String) {
        when (VoiceCommandRouter.parse(spoken)) {
            VoiceAction.OPEN_MAPS -> findViewById<View>(R.id.btnMaps).performClick()
            VoiceAction.OPEN_WIFI -> findViewById<View>(R.id.btnWifi).performClick()
            VoiceAction.OPEN_BATTERY -> findViewById<View>(R.id.btnBatteryHealth).performClick()
            VoiceAction.OPEN_EFFICIENCY -> findViewById<View>(R.id.btnEfficiency).performClick()
            VoiceAction.OPEN_GPS_CHECK -> speedGauge.performClick()
            VoiceAction.OPEN_DIM -> findViewById<View>(R.id.btnExtraDim).performClick()
            VoiceAction.OPEN_SPORT_REGEN -> findViewById<View>(R.id.btnSportRegen).performClick()
            VoiceAction.OPEN_ANDROID_AUTO -> findViewById<View>(R.id.btnAndroidAuto).performClick()
            VoiceAction.OPEN_CARPLAY -> findViewById<View>(R.id.btnCarPlay).performClick()
            VoiceAction.OPEN_STOCK_HOME -> repo.safeOpenStockHome(this)
            VoiceAction.OPEN_YOUTUBE -> repo.safeOpenUrl(this, "https://www.youtube.com")
            VoiceAction.OPEN_BROWSER -> repo.safeOpenUrl(this, "https://www.google.com")
            VoiceAction.OPEN_MAINTENANCE -> SafeDialogs.showMaintenanceDialog(this, prefs)
            VoiceAction.MEDIA_PLAY_PAUSE -> MediaControlHelper.sendPlayPause(this)
            VoiceAction.MEDIA_NEXT -> MediaControlHelper.sendNext(this)
            VoiceAction.MEDIA_PREV -> MediaControlHelper.sendPrevious(this)
            VoiceAction.UNKNOWN -> {
                if (prefs.apiBaseUrl.isNotBlank()) {
                    sendToMcpHub(spoken)
                } else {
                    Toast.makeText(this, "แปลงเสียงได้: \"$spoken\"", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    companion object {
        private const val REQ_LOCATION = 1001
        private const val REQ_VOICE = 1002
    }
}
