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
import androidx.core.content.ContextCompat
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
import com.netav.safelauncher.util.ReverseGeocoder
import com.netav.safelauncher.util.McpHubClient
import com.netav.safelauncher.util.MediaControlHelper
import com.netav.safelauncher.util.VoiceAction
import com.netav.safelauncher.util.VoiceCommandRouter
import com.netav.safelauncher.util.VoiceRecorderHelper
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SafeLauncherPrefs
    private lateinit var dbHelper: com.netav.safelauncher.data.NetaVDatabaseHelper
    private lateinit var repo: AppRepository
    private lateinit var gpsHelper: GpsSpeedHelper
    private var usbGpsActiveFix: Boolean = false
    private lateinit var voiceRecorder: VoiceRecorderHelper
    private val liveTripTracker = com.netav.safelauncher.util.LiveTripTracker()
    private var tripStartSocPercent: Int? = null
    private var lastCheckpointDistKm: Double = 0.0
    private var lastCheckpointTimeMs: Long = 0L
    private var lastCheckpointSoc: Int? = null
    private var checkpointInFlight: Boolean = false
    private var userStoppedTripThisSession: Boolean = false
    private var tripTickRunnable: Runnable? = null
    private var activeDashboardUpdater: (() -> Unit)? = null

    private lateinit var safeContainer: LinearLayout
    private lateinit var extraDimOverlay: View
    private lateinit var speedGauge: SpeedArcGaugeView
    private lateinit var statusPill: TextView
    private lateinit var txtLiveLocation: TextView
    private lateinit var txtMapsSub: TextView
    private lateinit var txtWifiSub: TextView
    private lateinit var txtAaSub: TextView
    private lateinit var txtCarPlaySub: TextView
    private lateinit var txtDimLabel: TextView
    private lateinit var txtBatterySummary: TextView
    private lateinit var txtMediaTitle: TextView
    private var activeMediaPackage: String? = null
    private lateinit var txtHeroEffValue: TextView
    private lateinit var txtHeroEffUnit: TextView
    private lateinit var txtHeroTariff: TextView
    private lateinit var txtTripSummaryStrip: TextView
    private lateinit var btnTripToggle: TextView
    private lateinit var txtHomeVolume: TextView
    private lateinit var txtHomeDim: TextView
    private lateinit var seekHomeVolume: android.widget.SeekBar
    private lateinit var seekHomeDim: android.widget.SeekBar
    private lateinit var audioManager: android.media.AudioManager
    private lateinit var txtDriveModeTitle: TextView
    private lateinit var txtDriveModeSub: TextView
    private lateinit var txtAppsCount: TextView
    private lateinit var imgDriveModeIcon: android.widget.ImageView
    private lateinit var btnDriveModeToggle: View
    private lateinit var pinnedHeader: TextView
    private lateinit var pinnedRecycler: RecyclerView

    private lateinit var pinnedAdapter: AppGridAdapter
    private lateinit var allAppsAdapter: AppGridAdapter
    private lateinit var swipeDetector: android.view.GestureDetector

    private var allApps: List<AppInfo> = emptyList()
    private var lastGpsSnapshot: GpsSnapshot = GpsSnapshot()
    private var lastPlaceText: String = ""
    private var lastWeatherBadge: String = ""
    private var isSportMode: Boolean = false
    private var lastModeSwitchMs: Long = 0L
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val modeCooldownRunnable = object : Runnable {
        override fun run() {
            val remainingMs = DRIVE_MODE_COOLDOWN_MS - (System.currentTimeMillis() - lastModeSwitchMs)
            if (remainingMs > 0L) {
                val sec = ((remainingMs + 999L) / 1000L).toInt()
                btnDriveModeToggle.isEnabled = false
                btnDriveModeToggle.alpha = 0.6f
                txtDriveModeSub.text = "กันกดซ้ำ • รอ $sec วิ..."
                uiHandler.postDelayed(this, 250L)
            } else {
                btnDriveModeToggle.isEnabled = true
                btnDriveModeToggle.alpha = 1.0f
                txtDriveModeSub.text = "แตะเพื่อสลับ Normal / Sport (ดีเลย์ 3 วิ)"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = SafeLauncherPrefs(this)
        com.netav.safelauncher.service.MediaSessionListenerService.lineReaderEnabled = prefs.lineReaderEnabled
        dbHelper = com.netav.safelauncher.data.NetaVDatabaseHelper(this)
        dbHelper.migrateFromPrefsIfEmpty(prefs)
        repo = AppRepository(this)
        gpsHelper = GpsSpeedHelper(this)
        com.netav.safelauncher.service.UsbGpsBridgeService.start(this)
        voiceRecorder = VoiceRecorderHelper(this)
        audioManager = getSystemService(AUDIO_SERVICE) as android.media.AudioManager

        bindViews()
        setupSwipeToMaps()
        setupLists()
        setupActions()
        setupHomeSliders()
        applySafeMarginsAndGrid()
        applyExtraDim()
        refreshApps()
        refreshBatterySummary()
        refreshHeroEfficiency()
        refreshNetworkStatus()
        handleIncomingSharedPin(intent)
    }

    override fun onStart() {
        super.onStart()
        gpsHelper.start { snap ->
            lastGpsSnapshot = snap
            val loc = snap.lastLocation
            if (loc != null) {
                if (!liveTripTracker.isActive()) {
                    maybeAutoStartTrip(loc.latitude, loc.longitude, loc.accuracy, snap.speedKmh, "GPS")
                } else {
                    liveTripTracker.addFix(loc.latitude, loc.longitude, loc.accuracy, snap.speedKmh)
                }
            }
            if (loc != null) {
                ReverseGeocoder.lookupPlaceThai(loc.latitude, loc.longitude) { place ->
                    lastPlaceText = place
                    runOnUiThread { renderLiveLocationLine() }
                }
                if (prefs.weatherBadgeEnabled || prefs.rainHeadlightAlertEnabled) {
                    com.netav.safelauncher.util.WeatherHelper.fetchWeatherStatus(loc.latitude, loc.longitude) { status ->
                        lastWeatherBadge = if (prefs.weatherBadgeEnabled) status.badge else ""
                        runOnUiThread {
                            renderLiveLocationLine()
                            if (status.isRaining && prefs.rainHeadlightAlertEnabled) {
                                maybeNotifyRainHeadlight()
                            }
                        }
                    }
                } else {
                    lastWeatherBadge = ""
                    runOnUiThread { renderLiveLocationLine() }
                }
            }
            runOnUiThread {
                if (loc == null && !usbGpsActiveFix) {
                    txtLiveLocation.text = when (snap.overallStatus) {
                        HealthStatus.WATCH -> "⌖ กำลังค้นหาสัญญาณ GPS..."
                        HealthStatus.NORMAL -> "⌖ กำลังอ่านชื่อสถานที่..."
                        else -> "⌖ ไม่สามารถใช้งาน GPS"
                    }
                }
                if (!usbGpsActiveFix) {
                    speedGauge.update(snap.speedKmh, snap.overallStatus)
                    refreshStatusPill()
                }
                if (liveTripTracker.isActive()) {
                    refreshTripUi()
                }
            }
        }
        val onUsbUpdate: (com.netav.safelauncher.util.UsbGpsUpdate) -> Unit = { u ->
            CrashLogger.info(this, "USB GPS: ${u.statusText}")
            val uLoc = u.location
            if (u.hasFix && uLoc != null) {
                usbGpsActiveFix = true
                lastGpsSnapshot = lastGpsSnapshot.copy(
                    lastLocation = uLoc,
                    speedKmh = uLoc.speed * 3.6f,
                    satellitesUsed = u.satellites,
                    overallStatus = HealthStatus.NORMAL,
                    verdictThai = u.statusText
                )
                if (!liveTripTracker.isActive()) {
                    maybeAutoStartTrip(uLoc.latitude, uLoc.longitude, uLoc.accuracy, uLoc.speed * 3.6f, "VK-162")
                } else {
                    liveTripTracker.addFix(uLoc.latitude, uLoc.longitude, uLoc.accuracy, uLoc.speed * 3.6f)
                }
                speedGauge.update(uLoc.speed * 3.6f, HealthStatus.NORMAL)
                refreshStatusPill()
                renderLiveLocationLine()
                ReverseGeocoder.lookupPlaceThai(uLoc.latitude, uLoc.longitude) { place ->
                    lastPlaceText = place
                    runOnUiThread { renderLiveLocationLine() }
                }
                if (prefs.weatherBadgeEnabled || prefs.rainHeadlightAlertEnabled) {
                    com.netav.safelauncher.util.WeatherHelper.fetchWeatherStatus(uLoc.latitude, uLoc.longitude) { status ->
                        lastWeatherBadge = if (prefs.weatherBadgeEnabled) status.badge else ""
                        runOnUiThread {
                            renderLiveLocationLine()
                            if (status.isRaining && prefs.rainHeadlightAlertEnabled) {
                                maybeNotifyRainHeadlight()
                            }
                        }
                    }
                } else {
                    renderLiveLocationLine()
                }
            } else {
                usbGpsActiveFix = false
                if (u.connected) {
                    txtLiveLocation.text = "⌖ ${u.statusText}"
                    setStatusPillWithDot(if (repo.isNetworkConnected()) "Wi-Fi ON" else "Wi-Fi OFF", "#FF9F0A")
                }
            }
        }
        com.netav.safelauncher.service.UsbGpsBridgeService.uiListener = onUsbUpdate
        com.netav.safelauncher.service.UsbGpsBridgeService.lastUpdate?.let(onUsbUpdate)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(com.netav.safelauncher.service.FloatingMicService.EXTRA_TRIGGER_VOICE, false) == true) {
            intent.removeExtra(com.netav.safelauncher.service.FloatingMicService.EXTRA_TRIGGER_VOICE)
            startVoiceInput()
        } else {
            handleIncomingSharedPin(intent)
        }
    }

    private fun handleIncomingSharedPin(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        intent.action = null
        val pin = com.netav.safelauncher.util.PinParser.parseSharedText(shared)
        if (pin == null) {
            Toast.makeText(this, "ไม่พบพิกัดในข้อความที่แชร์มา", Toast.LENGTH_SHORT).show()
            return
        }
        val d = resources.displayMetrics.density
        val pad = (18 * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val edtName = android.widget.EditText(this).apply {
            setText(pin.name)
            hint = "ชื่อหมุด (เช่น บ้าน / คอนโด / ที่ทำงาน)"
            isSingleLine = true
        }
        val chkHome = android.widget.CheckBox(this).apply {
            text = "ตั้งเป็น \"บ้าน\" (เรียกด้วยคำสั่ง \"กลับบ้าน\")"
            isChecked = true
        }
        val txtCoords = TextView(this).apply {
            text = String.format(Locale.US, "พิกัด: %.6f, %.6f", pin.latitude, pin.longitude)
            textSize = 12f
        }
        box.addView(txtCoords)
        box.addView(edtName)
        box.addView(chkHome)

        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("บันทึกหมุดจากแผนที่ (เก็บในเครื่องเท่านั้น)")
            .setView(box)
            .setNegativeButton("ยกเลิก", null)
            .setPositiveButton("บันทึกหมุด") { _, _ ->
                val name = edtName.text.toString().trim().ifEmpty { pin.name }
                prefs.upsertSavedPin(
                    SafeLauncherPrefs.SavedPin(
                        name = name,
                        latitude = pin.latitude,
                        longitude = pin.longitude,
                        isHome = chkHome.isChecked
                    )
                )
                CrashLogger.info(this, "Saved pin: $name (home=${chkHome.isChecked})")
                Toast.makeText(
                    this,
                    "บันทึกหมุด \"$name\" แล้ว${if (chkHome.isChecked) " • พูด \"กลับบ้าน\" ได้เลย!" else ""}",
                    Toast.LENGTH_LONG
                ).show()
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        refreshApps()
        refreshNetworkStatus()
        refreshBatterySummary()
        refreshHeroEfficiency()
        syncVolumeSlider()
        refreshMediaTitle()
    }

    override fun onStop() {
        com.netav.safelauncher.service.UsbGpsBridgeService.uiListener = null
        gpsHelper.stop()
        super.onStop()
    }

    private fun bindViews() {
        safeContainer = findViewById(R.id.safeContentContainer)
        extraDimOverlay = findViewById(R.id.extraDimOverlay)
        speedGauge = findViewById(R.id.speedGauge)
        statusPill = findViewById(R.id.statusPill)
        txtLiveLocation = findViewById(R.id.txtLiveLocation)
        txtMapsSub = findViewById(R.id.txtMapsSub)
        txtWifiSub = findViewById(R.id.txtWifiSub)
        txtAaSub = findViewById(R.id.txtAaSub)
        txtCarPlaySub = findViewById(R.id.txtCarPlaySub)
        txtDimLabel = findViewById(R.id.txtDimLabel)
        txtBatterySummary = findViewById(R.id.txtBatterySummary)
        txtMediaTitle = findViewById(R.id.txtMediaTitle)
        txtHeroEffValue = findViewById(R.id.txtHeroEffValue)
        txtHeroEffUnit = findViewById(R.id.txtHeroEffUnit)
        txtHeroTariff = findViewById(R.id.txtHeroTariff)
        txtTripSummaryStrip = findViewById(R.id.txtTripSummaryStrip)
        btnTripToggle = findViewById(R.id.btnTripToggle)
        txtHomeVolume = findViewById(R.id.txtHomeVolume)
        txtHomeDim = findViewById(R.id.txtHomeDim)
        seekHomeVolume = findViewById(R.id.seekHomeVolume)
        seekHomeDim = findViewById(R.id.seekHomeDim)
        txtDriveModeTitle = findViewById(R.id.txtDriveModeTitle)
        txtDriveModeSub = findViewById(R.id.txtDriveModeSub)
        txtAppsCount = findViewById(R.id.txtAppsCount)
        imgDriveModeIcon = findViewById(R.id.imgDriveModeIcon)
        btnDriveModeToggle = findViewById(R.id.btnDriveModeToggle)
        pinnedHeader = findViewById(R.id.pinnedHeader)
        pinnedRecycler = findViewById(R.id.pinnedRecycler)
    }

    private fun setupSwipeToMaps() {
        swipeDetector = android.view.GestureDetector(
            this,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onFling(
                    e1: android.view.MotionEvent?,
                    e2: android.view.MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    val startX = e1?.x ?: return false
                    val startY = e1.y
                    val dx = e2.x - startX
                    val dy = e2.y - startY
                    // Swipe LEFT from right to left (ignore vertical scrolling and SeekBar drags)
                    if (dx < -160f && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.6f && kotlin.math.abs(velocityX) > 250f) {
                        val mapsPkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
                        if (mapsPkg != null) {
                            repo.safeLaunchPackage(this@MainActivity, mapsPkg, "ไม่พบแอปแผนที่")
                            return true
                        }
                    }
                    return false
                }
            }
        )
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        // Only trigger swipe-left in the upper/middle hero & button area (never hijack Volume/Dim sliders)
        if (::swipeDetector.isInitialized && ev.y > 260f && ev.y < resources.displayMetrics.heightPixels - 600f) {
            swipeDetector.onTouchEvent(ev)
        }
        return super.dispatchTouchEvent(ev)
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
        pinnedRecycler.adapter = pinnedAdapter
    }

    private fun setupActions() {
        speedGauge.setOnClickListener {
            SafeDialogs.showGpsCheckDialog(
                this,
                gpsHelper,
                repo,
                usbOverrideSnapshot = if (usbGpsActiveFix) lastGpsSnapshot else null
            ) {
                requestLocationPermissionIfNeeded()
            }
        }
        txtLiveLocation.setOnClickListener {
            SafeDialogs.showGpsCheckDialog(
                this,
                gpsHelper,
                repo,
                usbOverrideSnapshot = if (usbGpsActiveFix) lastGpsSnapshot else null
            ) {
                requestLocationPermissionIfNeeded()
            }
        }

        findViewById<View>(R.id.btnMaps).apply {
            setOnClickListener {
                val pkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
                val loc = lastGpsSnapshot.lastLocation
                repo.safeOpenMapsAtLocation(
                    this@MainActivity,
                    pkg,
                    loc?.latitude,
                    loc?.longitude,
                    zoom = 16,
                    fallbackMessage = "ยังไม่พบแอปแผนที่ (Organic Maps / Waze / OsmAnd) — กดค้างเพื่อเลือกเอง"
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

        findViewById<View>(R.id.btnExtraDim).setOnClickListener {
            SafeDialogs.showExtraDimDialog(this, prefs) { applyExtraDim() }
        }

        findViewById<View>(R.id.btnEfficiency).setOnClickListener {
            SafeDialogs.showEfficiencyDialog(this, prefs)
        }
        findViewById<View>(R.id.heroEfficiencyCard).setOnClickListener {
            SafeDialogs.showEfficiencyDialog(this, prefs)
        }

        findViewById<View>(R.id.btnSportRegen).apply {
            setOnClickListener {
                showAppSettingsDialog()
            }
            setOnLongClickListener {
                showAppSettingsDialog()
                true
            }
        }

        findViewById<View>(R.id.btnBatteryHealth).apply {
            setOnClickListener {
                SafeDialogs.showBatteryHealthDialog(this@MainActivity, prefs, repo, allApps) {
                    refreshBatterySummary()
        refreshHeroEfficiency()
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
        btnDriveModeToggle.setOnClickListener {
            onDriveModeToggleClicked()
        }
        findViewById<View>(R.id.btnOpenApps).setOnClickListener {
            showAllAppsDialog()
        }
        findViewById<View>(R.id.btnQuickHealthPill).setOnClickListener {
            openUnifiedHealth(false)
        }
        findViewById<View>(R.id.btnQuickMapsPill).setOnClickListener {
            val mapsPkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
            repo.safeLaunchPackage(this, mapsPkg, "ไม่พบแอปแผนที่ (เช่น Organic Maps / Waze)")
        }
        findViewById<View>(R.id.btnAnalysis).setOnClickListener {
            showAnalysisDialog()
        }
        findViewById<View>(R.id.btnMediaPrev).setOnClickListener {
            com.netav.safelauncher.service.MediaSessionListenerService.previous(this)
            uiHandler.postDelayed({ refreshMediaTitle() }, 350L)
        }
        findViewById<View>(R.id.btnMediaPlayPause).setOnClickListener {
            com.netav.safelauncher.service.MediaSessionListenerService.playPause(this)
            uiHandler.postDelayed({ refreshMediaTitle() }, 350L)
        }
        findViewById<View>(R.id.btnMediaNext).setOnClickListener {
            com.netav.safelauncher.service.MediaSessionListenerService.next(this)
            uiHandler.postDelayed({ refreshMediaTitle() }, 350L)
        }
        txtMediaTitle.setOnClickListener {
            val playingPkg = activeMediaPackage
            if (!com.netav.safelauncher.service.MediaSessionListenerService.isNotificationAccessEnabled(this)) {
                Toast.makeText(this, "เปิดสิทธิ์ Notification Access เพื่อแสดงชื่อเพลง/คลิปจาก Brave/YouTube", Toast.LENGTH_LONG).show()
                repo.safeOpenSettings(this, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            } else if (!playingPkg.isNullOrBlank()) {
                repo.safeLaunchPackage(this, playingPkg, "เปิดแอปสื่อไม่ได้")
            }
        }
        findViewById<View>(R.id.tripSummaryStrip).setOnClickListener {
            showTripDashboardDialog()
        }
        btnTripToggle.setOnClickListener {
            onTripToggleClicked()
        }
        findViewById<View>(R.id.btnStripMaintenance).setOnClickListener {
            SafeDialogs.showMaintenanceDialog(this, prefs)
        }
        findViewById<View>(R.id.heroEfficiencyCard).setOnClickListener {
            showTripDashboardDialog()
        }
    }

    private fun findPairedObdDevice(client: com.netav.safelauncher.obd.Elm327BluetoothClient): android.bluetooth.BluetoothDevice? {
        val paired = try {
            client.listPairedDevices()
        } catch (_: Exception) {
            emptyList()
        }
        return paired.firstOrNull {
            val n = (it.name ?: "").uppercase()
            n.contains("OBD") || n.contains("ELM") || n.contains("VGATE") ||
                n.contains("VLINK") || n.contains("V-LINK") || n.contains("ICAR")
        }
    }

    private fun captureTripStartSocFromObd() {
        tripStartSocPercent = null
        lastCheckpointDistKm = 0.0
        lastCheckpointTimeMs = android.os.SystemClock.elapsedRealtime()
        lastCheckpointSoc = null
        checkpointInFlight = false
        val elmClient = com.netav.safelauncher.obd.Elm327BluetoothClient(this)
        val obdTarget = findPairedObdDevice(elmClient)
        if (obdTarget == null) {
            elmClient.release()
            return
        }
        elmClient.readSnapshotOnce(obdTarget.address) { snap ->
            runOnUiThread {
                if (snap.connected && snap.hvSocPercent != null) {
                    tripStartSocPercent = snap.hvSocPercent
                    lastCheckpointSoc = snap.hvSocPercent
                    CrashLogger.info(this, "Auto-Trip start SOC=${snap.hvSocPercent}% (22F015)")
                }
                elmClient.release()
            }
        }
    }

    /**
     * Zero-bloat GPS checkpoint: saves ONLY calculated segment summaries (never raw 1Hz lat/lon rows)
     * every >= 1.0 km OR >= 5 min (with >= 0.2 km moved) to update EV efficiency live in SQLite.
     */
    private fun maybeSaveGpsCheckpoint(live: com.netav.safelauncher.util.LiveTripState) {
        if (checkpointInFlight) return
        val now = android.os.SystemClock.elapsedRealtime()
        val deltaKm = live.distanceKm - lastCheckpointDistKm
        val elapsedMs = now - lastCheckpointTimeMs
        val shouldSave = deltaKm >= 1.0 || (elapsedMs >= 5 * 60_000L && deltaKm >= 0.2)
        if (!shouldSave) return

        checkpointInFlight = true
        val snapDist = live.distanceKm
        val startSoc = lastCheckpointSoc
        val elmClient = com.netav.safelauncher.obd.Elm327BluetoothClient(this)
        val obdTarget = findPairedObdDevice(elmClient)

        fun commitSegment(endSoc: Int?) {
            val s = (startSoc ?: endSoc ?: 0).toDouble()
            val e = (endSoc ?: startSoc ?: 0).toDouble()
            val useS = if (s > e) s else 0.0
            val useE = if (s > e) e else 0.0
            prefs.addTripRecord(
                com.netav.safelauncher.data.TripEfficiencyRecord(
                    timestampMs = System.currentTimeMillis(),
                    label = if (useS > useE) "GPS+OBD Seg" else "GPS Seg",
                    socStartPercent = useS,
                    socEndPercent = useE,
                    distanceKm = deltaKm,
                    batteryCapacityKwh = prefs.batteryCapacityKwh,
                    tariffId = prefs.selectedTariffId,
                    bahtPerKwh = prefs.getCurrentTariffRate()
                )
            )
            lastCheckpointDistKm = snapDist
            lastCheckpointTimeMs = now
            if (endSoc != null) lastCheckpointSoc = endSoc
            checkpointInFlight = false
            refreshHeroEfficiency()
            CrashLogger.info(
                this,
                String.format(Locale.US, "GPS checkpoint saved: +%.2f km (SOC %s->%s)", deltaKm, startSoc ?: "--", endSoc ?: "--")
            )
        }

        if (obdTarget != null) {
            elmClient.readSnapshotOnce(obdTarget.address) { snap ->
                runOnUiThread {
                    val endSoc = if (snap.connected) snap.hvSocPercent else null
                    commitSegment(endSoc)
                    elmClient.release()
                }
            }
        } else {
            elmClient.release()
            commitSegment(null)
        }
    }

    private fun maybeAutoStartTrip(
        lat: Double,
        lon: Double,
        accuracy: Float,
        speedKmh: Float?,
        sourceLabel: String
    ) {
        if (!prefs.autoTripEnabled || userStoppedTripThisSession || liveTripTracker.isActive()) return
        liveTripTracker.start()
        liveTripTracker.addFix(lat, lon, accuracy, speedKmh)
        runOnUiThread {
            captureTripStartSocFromObd()
            startTripTicker()
            refreshTripUi()
            CrashLogger.info(this, "Auto-Trip started via $sourceLabel")
            Toast.makeText(this, "🚗 เริ่มบันทึกทริปอัตโนมัติแล้ว ($sourceLabel)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onTripToggleClicked() {
        if (!liveTripTracker.isActive()) {
            userStoppedTripThisSession = false
            liveTripTracker.start()
            captureTripStartSocFromObd()
            startTripTicker()
            refreshTripUi()
            CrashLogger.info(this, "Live trip started")
            Toast.makeText(this, "เริ่มจับระยะทางแล้ว", Toast.LENGTH_SHORT).show()
        } else {
            userStoppedTripThisSession = true
            val finished = liveTripTracker.stop()
            stopTripTicker()
            refreshTripUi()
            showFinishTripDialog(finished)
        }
    }

    private fun startTripTicker() {
        stopTripTicker()
        val r = object : Runnable {
            override fun run() {
                if (!liveTripTracker.isActive()) return
                refreshTripUi()
                activeDashboardUpdater?.invoke()
                uiHandler.postDelayed(this, 1000L)
            }
        }
        tripTickRunnable = r
        uiHandler.postDelayed(r, 1000L)
    }

    private fun stopTripTicker() {
        tripTickRunnable?.let { uiHandler.removeCallbacks(it) }
        tripTickRunnable = null
    }

    private fun refreshTripUi() {
        val records = prefs.getTripRecords()
        val totalSavedDist = records.sumOf { it.distanceKm.coerceAtLeast(0.0) }
        val avgKmPerKwh = com.netav.safelauncher.util.EfficiencyCalculator.averageKmPerKwh(records)
        if (liveTripTracker.isActive()) {
            val live = liveTripTracker.snapshot()
            val timeStr = com.netav.safelauncher.util.LiveTripTracker.formatElapsed(live.elapsedSeconds)
            txtTripSummaryStrip.text = String.format(
                Locale.US,
                "● %.2f กม. · %s · Avg %.0f km/h",
                live.distanceKm,
                timeStr,
                live.avgSpeedKmh
            )
            txtTripSummaryStrip.setTextColor(android.graphics.Color.parseColor("#30D158"))
            btnTripToggle.text = "■ จบทริป"
            btnTripToggle.setBackgroundResource(R.drawable.bg_tile_slate)
            btnTripToggle.setTextColor(android.graphics.Color.parseColor("#FF6A3D"))
            maybeSaveGpsCheckpoint(live)
        } else {
            val effStr = if (avgKmPerKwh > 0.0) String.format(Locale.US, "%.2f km/kWh", avgKmPerKwh) else "-- km/kWh"
            txtTripSummaryStrip.text = String.format(
                Locale.US,
                "สะสม %.1f กม. · เฉลี่ย %s · %d ทริป",
                totalSavedDist,
                effStr,
                records.size
            )
            txtTripSummaryStrip.setTextColor(android.graphics.Color.parseColor("#B8C0CC"))
            btnTripToggle.text = "▶ เริ่มทริป"
            btnTripToggle.setBackgroundResource(R.drawable.bg_tile_emerald)
            btnTripToggle.setTextColor(android.graphics.Color.parseColor("#30D158"))
        }
        activeDashboardUpdater?.invoke()
    }

    private fun showFinishTripDialog(finished: com.netav.safelauncher.util.LiveTripState) {
        val timeStr = com.netav.safelauncher.util.LiveTripTracker.formatElapsed(finished.elapsedSeconds)
        val deviceBatteryPct = try {
            val bm = getSystemService(BATTERY_SERVICE) as? android.os.BatteryManager
            bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        } catch (_: Exception) {
            null
        }

        val elmClient = com.netav.safelauncher.obd.Elm327BluetoothClient(this)
        val obdTarget = findPairedObdDevice(elmClient)
        val capturedStartSoc = tripStartSocPercent
        tripStartSocPercent = null

        val d = resources.displayMetrics.density
        val pad = (18 * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val txtSummary = TextView(this).apply {
            setTextColor(android.graphics.Color.parseColor("#E6EDF3"))
            textSize = 13f
        }
        val txtSources = TextView(this).apply {
            setTextColor(android.graphics.Color.parseColor("#8B949E"))
            textSize = 12f
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        box.addView(txtSummary)
        box.addView(txtSources)

        fun renderSummary(obdNote: String, savedNote: String) {
            txtSummary.text = String.format(
                Locale.US,
                "ระยะทาง (GPS): %.2f กม.\nเวลาเดินทาง: %s\nความเร็วเฉลี่ย: %.1f km/h · สูงสุด: %.0f km/h\n%s",
                finished.distanceKm,
                timeStr,
                finished.avgSpeedKmh,
                finished.maxSpeedKmh,
                savedNote
            )
            txtSources.text = buildString {
                appendLine("แหล่งข้อมูลอัตโนมัติ (ไม่ต้องกรอกเอง):")
                appendLine("• GPS: ${if (finished.fixCount > 0) "จับได้ ${finished.fixCount} จุด" else "ไม่พบสัญญาณ (จอรถรุ่นนี้ไม่มี GPS ในตัว)"}")
                appendLine("• OBD2 (Read-Only): $obdNote")
                append("• แบตเครื่อง: ${deviceBatteryPct?.let { "$it%" } ?: "ไม่รายงาน"}")
            }
        }

        fun saveTripRecord(startSoc: Int?, endSoc: Int?): String {
            val remainingKm = (finished.distanceKm - lastCheckpointDistKm).coerceAtLeast(0.0)
            if (remainingKm <= 0.05) {
                return if (finished.distanceKm > 0.05) "✓ บันทึกระยะทาง GPS ครบทุกช่วงแล้ว (${String.format(Locale.US, "%.2f", finished.distanceKm)} กม.)"
                else "ไม่มีระยะทางจาก GPS — ไม่บันทึกทริปว่าง"
            }
            val s = (startSoc ?: endSoc ?: 0).toDouble()
            val e = (endSoc ?: startSoc ?: 0).toDouble()
            val useS = if (s >= e) s else 0.0
            val useE = if (s >= e) e else 0.0
            prefs.addTripRecord(
                com.netav.safelauncher.data.TripEfficiencyRecord(
                    timestampMs = System.currentTimeMillis(),
                    label = if (useS > useE) "OBD Auto Trip" else "Auto Trip",
                    socStartPercent = useS,
                    socEndPercent = useE,
                    distanceKm = remainingKm,
                    batteryCapacityKwh = prefs.batteryCapacityKwh,
                    tariffId = prefs.selectedTariffId,
                    bahtPerKwh = prefs.getCurrentTariffRate()
                )
            )
            lastCheckpointDistKm = finished.distanceKm
            refreshHeroEfficiency()
            val socInfo = if (startSoc != null && endSoc != null) " · SOC $startSoc% → $endSoc%" else ""
            CrashLogger.info(this, "Auto trip saved: ${String.format(Locale.US, "%.2f", remainingKm)} km ($timeStr)$socInfo")
            return if (startSoc != null && endSoc != null) {
                "✓ บันทึกทริปอัตโนมัติแล้ว (SOC $startSoc% → $endSoc%)"
            } else {
                "✓ บันทึกทริปอัตโนมัติแล้ว"
            }
        }

        if (obdTarget != null) {
            renderSummary("กำลังอ่าน SOC/12V จาก ${obdTarget.name ?: obdTarget.address}...", "รอสักครู่เพื่อบันทึกพร้อมค่าแบตจริง...")
            elmClient.readSnapshotOnce(obdTarget.address) { snap ->
                runOnUiThread {
                    if (snap.connected) {
                        val savedNote = saveTripRecord(capturedStartSoc, snap.hvSocPercent)
                        prefs.addBatteryHealthRecord(
                            record = com.netav.safelauncher.data.BatteryHealthRecord(
                                timestampMs = System.currentTimeMillis(),
                                aux12vVoltage = snap.aux12vVoltage,
                                isReadyOrCharging = false,
                                hvSohPercent = null,
                                hvDeltaMv = null,
                                hvTempC = snap.ecuTempC?.toDouble(),
                                bcuLatencyMs = snap.bcuLatencyMs,
                                notes = "Auto Trip End (${snap.deviceName}, SOC=${snap.hvSocPercent ?: "--"}%, PackV=${snap.packVoltageV ?: "--"}V)"
                            ),
                            source = "obd2_auto_trip",
                            hvPackVoltage = snap.packVoltageV
                        )
                        refreshBatterySummary()
                        renderSummary(
                            "SOC=${snap.hvSocPercent ?: "--"}% · 12V=${snap.aux12vVoltage ?: "--"}V · BCU=${snap.bcuLatencyMs ?: "--"}ms (บันทึกแล้ว)",
                            savedNote
                        )
                    } else {
                        val savedNote = saveTripRecord(capturedStartSoc, null)
                        renderSummary(snap.statusMessage, savedNote)
                    }
                    elmClient.release()
                }
            }
        } else {
            elmClient.release()
            val savedNote = saveTripRecord(capturedStartSoc, null)
            renderSummary("ยังไม่จับคู่หัวอ่าน ELM327", savedNote)
        }

        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("สรุปสิ้นสุดทริป (อัตโนมัติ)")
            .setView(box)
            .setPositiveButton("ตกลง", null)
            .show()
    }

    private fun showTripDashboardDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_trip_dashboard, null)
        val txtLiveStatus = view.findViewById<TextView>(R.id.txtDashLiveStatus)
        val txtLiveMetrics = view.findViewById<TextView>(R.id.txtDashLiveMetrics)
        val txtTotalDist = view.findViewById<TextView>(R.id.txtDashTotalDist)
        val txtTripCount = view.findViewById<TextView>(R.id.txtDashTripCount)
        val txtAvgDist = view.findViewById<TextView>(R.id.txtDashAvgDist)
        val txtAvgEff = view.findViewById<TextView>(R.id.txtDashAvgEff)
        val txtTotalEnergy = view.findViewById<TextView>(R.id.txtDashTotalEnergy)
        val txtAvgCostKm = view.findViewById<TextView>(R.id.txtDashAvgCostKm)
        val txtTotalCost = view.findViewById<TextView>(R.id.txtDashTotalCost)
        val btnToggle = view.findViewById<android.widget.Button>(R.id.btnDashToggleTrip)

        fun update() {
            val records = prefs.getTripRecords()
            val live = liveTripTracker.snapshot()
            val totalDist = records.sumOf { it.distanceKm.coerceAtLeast(0.0) } + (if (live.active) live.distanceKm else 0.0)
            val totalEnergy = records.sumOf { it.energyUsedKwh.coerceAtLeast(0.0) }
            val totalCost = records.sumOf { it.totalCostBaht.coerceAtLeast(0.0) }
            val avgDist = if (records.isNotEmpty()) records.sumOf { it.distanceKm } / records.size else 0.0
            val avgEff = com.netav.safelauncher.util.EfficiencyCalculator.averageKmPerKwh(records)
            val avgCostKm = com.netav.safelauncher.util.EfficiencyCalculator.averageBahtPerKm(records)

            if (live.active) {
                txtLiveStatus.text = "● กำลังจับระยะทางเรียลไทม์..."
                txtLiveStatus.setTextColor(android.graphics.Color.parseColor("#30D158"))
                btnToggle.text = "■ สิ้นสุดระยะทาง & บันทึกทริป"
                btnToggle.setBackgroundResource(R.drawable.bg_tile_slate)
                btnToggle.setTextColor(android.graphics.Color.parseColor("#FF6A3D"))
            } else {
                txtLiveStatus.text = "สถานะ: พร้อมเริ่มจับระยะทาง"
                txtLiveStatus.setTextColor(android.graphics.Color.parseColor("#6EA8FF"))
                btnToggle.text = "▶ เริ่มจับระยะทาง"
                btnToggle.setBackgroundResource(R.drawable.bg_tile_emerald)
                btnToggle.setTextColor(android.graphics.Color.parseColor("#30D158"))
            }
            txtLiveMetrics.text = String.format(
                Locale.US,
                "%.2f กม.  ·  %s  ·  เฉลี่ย %.1f km/h  ·  สูงสุด %.0f km/h",
                live.distanceKm,
                com.netav.safelauncher.util.LiveTripTracker.formatElapsed(live.elapsedSeconds),
                live.avgSpeedKmh,
                live.maxSpeedKmh
            )
            txtTotalDist.text = String.format(Locale.US, "%.1f กม.", totalDist)
            txtTripCount.text = "${records.size} ทริป"
            txtAvgDist.text = String.format(Locale.US, "%.1f กม.", avgDist)
            txtAvgEff.text = if (avgEff > 0.0) String.format(Locale.US, "%.2f km/kWh", avgEff) else "--"
            txtTotalEnergy.text = String.format(Locale.US, "พลังงานรวม %.1f kWh", totalEnergy)
            txtAvgCostKm.text = if (avgCostKm > 0.0) String.format(Locale.US, "%.2f ฿/กม.", avgCostKm) else "-- ฿/กม."
            txtTotalCost.text = String.format(Locale.US, "สะสมรวม %,.0f ฿", totalCost)
        }

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        activeDashboardUpdater = { update() }
        dialog.setOnDismissListener { activeDashboardUpdater = null }

        btnToggle.setOnClickListener {
            if (liveTripTracker.isActive()) {
                dialog.dismiss()
            }
            onTripToggleClicked()
            if (dialog.isShowing) update()
        }
        view.findViewById<View>(R.id.btnDashOpenTariff).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showEfficiencyDialog(this, prefs)
        }
        view.findViewById<View>(R.id.btnDashClose).setOnClickListener {
            dialog.dismiss()
        }
        update()
        dialog.show()
    }

    private fun setupHomeSliders() {
        val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        seekHomeVolume.max = maxVol
        syncVolumeSlider()
        seekHomeVolume.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, progress, 0)
                    txtHomeVolume.text = progress.toString()
                }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })

        seekHomeDim.max = SafeLauncherPrefs.MAX_EXTRA_DIM_PERCENT
        seekHomeDim.progress = prefs.extraDimPercent
        txtHomeDim.text = "${prefs.extraDimPercent}%"
        seekHomeDim.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.extraDimPercent = progress
                    applyExtraDim()
                }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
    }

    private fun syncVolumeSlider() {
        if (!::audioManager.isInitialized || !::seekHomeVolume.isInitialized) return
        val cur = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        seekHomeVolume.progress = cur
        txtHomeVolume.text = cur.toString()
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
    }

    private fun onDriveModeToggleClicked() {
        val now = System.currentTimeMillis()
        if (now - lastModeSwitchMs < DRIVE_MODE_COOLDOWN_MS) {
            return
        }
        lastModeSwitchMs = now
        isSportMode = !isSportMode
        val modeName = if (isSportMode) "SPORT" else "NORMAL"
        val modeColor = if (isSportMode) {
            android.graphics.Color.parseColor("#FF6A3D")
        } else {
            android.graphics.Color.parseColor("#6EA8FF")
        }
        txtDriveModeTitle.text = "โหมดขับ: $modeName"
        txtDriveModeTitle.setTextColor(modeColor)
        imgDriveModeIcon.setColorFilter(modeColor)
        uiHandler.removeCallbacks(modeCooldownRunnable)
        uiHandler.post(modeCooldownRunnable)
        CrashLogger.info(this, "Drive mode toggle requested: $modeName (cooldown 3s)")

        if (prefs.apiBaseUrl.isNotBlank()) {
            sendToMcpHub("สลับโหมดขับขี่ $modeName")
        } else {
            Toast.makeText(this, "สลับเป็น $modeName (บันทึกฝั่งหน้าจอ • ยังไม่ต่อ MCP/Macro)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAnalysisDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_analysis, null)
        val tabDaily = view.findViewById<TextView>(R.id.tabAnalysisDaily)
        val tabMonthly = view.findViewById<TextView>(R.id.tabAnalysisMonthly)
        val tabYearly = view.findViewById<TextView>(R.id.tabAnalysisYearly)
        val tabAll = view.findViewById<TextView>(R.id.tabAnalysisAll)
        val txtTotalDist = view.findViewById<TextView>(R.id.txtAnTotalDist)
        val txtTripCount = view.findViewById<TextView>(R.id.txtAnTripCount)
        val txtAvgEff = view.findViewById<TextView>(R.id.txtAnAvgEff)
        val txtKwh100 = view.findViewById<TextView>(R.id.txtAnKwh100)
        val txtEnergyCost = view.findViewById<TextView>(R.id.txtAnEnergyCost)
        val txtCostPerKm = view.findViewById<TextView>(R.id.txtAnCostPerKm)
        val txtMaintCost = view.findViewById<TextView>(R.id.txtAnMaintCost)
        val txtTrueTotal = view.findViewById<TextView>(R.id.txtAnTrueTotal)
        val txtInsights = view.findViewById<TextView>(R.id.txtAnInsights)
        val txtBreakdownTitle = view.findViewById<TextView>(R.id.txtAnBreakdownTitle)
        val txtBreakdownList = view.findViewById<TextView>(R.id.txtAnBreakdownList)

        val tabs = listOf(
            tabDaily to com.netav.safelauncher.util.AnalysisPeriod.DAILY,
            tabMonthly to com.netav.safelauncher.util.AnalysisPeriod.MONTHLY,
            tabYearly to com.netav.safelauncher.util.AnalysisPeriod.YEARLY,
            tabAll to com.netav.safelauncher.util.AnalysisPeriod.ALL
        )

        fun render(period: com.netav.safelauncher.util.AnalysisPeriod) {
            tabs.forEach { (tv, p) ->
                if (p == period) {
                    tv.setBackgroundResource(R.drawable.bg_tile_emerald)
                    tv.setTextColor(android.graphics.Color.parseColor("#30D158"))
                    tv.setTypeface(null, android.graphics.Typeface.BOLD)
                } else {
                    tv.setBackgroundResource(R.drawable.bg_tile_slate)
                    tv.setTextColor(android.graphics.Color.parseColor("#B8C0CC"))
                    tv.setTypeface(null, android.graphics.Typeface.NORMAL)
                }
            }

            val tripsForAnalysis = try {
                dbHelper.getAllTrips().ifEmpty { prefs.getTripRecords() }
            } catch (_: Exception) {
                prefs.getTripRecords()
            }
            val s = com.netav.safelauncher.util.TripAnalyticsAggregator.summarize(
                trips = tripsForAnalysis,
                maintLogs = prefs.getMaintenanceLogs(),
                period = period,
                batteryCapacityKwh = prefs.batteryCapacityKwh
            )

            txtTotalDist.text = String.format(Locale.US, "%.1f กม.", s.totalDistanceKm)
            txtTripCount.text = "${s.totalTrips} ทริป"
            txtAvgEff.text = if (s.avgKmPerKwh > 0.0) String.format(Locale.US, "%.2f km/kWh", s.avgKmPerKwh) else "--"
            txtKwh100.text = if (s.kwhPer100Km > 0.0) String.format(Locale.US, "%.1f kWh/100 กม.", s.kwhPer100Km) else "-- kWh/100 กม."
            txtEnergyCost.text = String.format(Locale.US, "%,.0f ฿", s.totalEnergyCostBaht)
            txtCostPerKm.text = if (s.avgBahtPerKm > 0.0) String.format(Locale.US, "%.2f ฿/กม.", s.avgBahtPerKm) else "-- ฿/กม."
            txtMaintCost.text = String.format(Locale.US, "%,.0f ฿", s.totalMaintCostBaht)
            txtTrueTotal.text = String.format(Locale.US, "รวมทั้งหมด %,.0f ฿", s.totalEnergyCostBaht + s.totalMaintCostBaht)

            val insightLines = mutableListOf<String>()
            if (s.estRange100Km > 0.0) {
                insightLines.add(String.format(Locale.US, "• ระยะวิ่งจริงคาดการณ์: %.0f กม. (100%%) · %.0f กม. (สำรอง 20%%)", s.estRange100Km, s.estRange80Km))
            }
            if (s.totalDistanceKm > 0.0 && s.totalEnergyCostBaht > 0.0) {
                insightLines.add(String.format(Locale.US, "• เทียบรถน้ำมัน (~3.20 ฿/กม.): ประหยัดได้ ~%,.0f ฿", s.estFuelSavedBaht))
            }
            if (s.totalDistanceKm > 0.0 && s.totalMaintCostBaht > 0.0) {
                val truePerKm = (s.totalEnergyCostBaht + s.totalMaintCostBaht) / s.totalDistanceKm
                insightLines.add(String.format(Locale.US, "• ต้นทุนจริงรวมค่าไฟ+ซ่อม: %.2f ฿/กม.", truePerKm))
            }
            txtInsights.text = if (insightLines.isEmpty()) {
                "บันทึกทริปและ % แบตที่ใช้เพื่อคำนวณระยะวิ่งจริงและเทียบค่าน้ำมันที่ประหยัดได้"
            } else {
                insightLines.joinToString("\n")
            }

            txtBreakdownTitle.text = "สรุปแยก${period.labelThai}"
            txtBreakdownList.text = if (s.buckets.isEmpty()) {
                "ยังไม่มีข้อมูลทริปหรือค่าซ่อมบำรุง"
            } else {
                s.buckets.take(15).joinToString("\n") { b ->
                    val eff = if (b.avgKmPerKwh > 0.0) String.format(Locale.US, "%.1f km/kWh", b.avgKmPerKwh) else "--"
                    val maint = if (b.maintCostBaht > 0.0) String.format(Locale.US, " | ซ่อม %,.0f฿", b.maintCostBaht) else ""
                    String.format(Locale.US, "%s · %.1f กม. (%d) · %s · %,.0f฿%s", b.key, b.distanceKm, b.tripCount, eff, b.energyCostBaht, maint)
                }
            }
        }

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        tabs.forEach { (tv, p) ->
            tv.setOnClickListener { render(p) }
        }
        view.findViewById<View>(R.id.btnAnOpenMaint).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showMaintenanceDialog(this, prefs)
        }
        view.findViewById<View>(R.id.btnAnClose).setOnClickListener {
            dialog.dismiss()
        }
        render(com.netav.safelauncher.util.AnalysisPeriod.DAILY)
        dialog.show()
    }

    private fun showAppSettingsDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_app_settings, null)
        val dialog = android.app.AlertDialog.Builder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        view.findViewById<View>(R.id.optSettingsMargins).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showMarginsDialog(this, prefs) { applySafeMarginsAndGrid() }
        }
        view.findViewById<View>(R.id.optSettingsTariff).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showEfficiencyDialog(this, prefs)
        }
        view.findViewById<View>(R.id.optSettingsApi).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showApiKeyDialog(this, prefs)
        }
        view.findViewById<View>(R.id.optSettingsMaintenance).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showMaintenanceDialog(this, prefs)
        }
        val txtMicState = view.findViewById<TextView>(R.id.txtFloatingMicState)
        fun refreshMicState() {
            val on = prefs.floatingMicEnabled && Settings.canDrawOverlays(this)
            txtMicState.text = if (on) "ON" else "OFF"
            txtMicState.setTextColor(
                getColor(if (on) R.color.ev_emerald else R.color.ev_text_muted)
            )
        }
        refreshMicState()

        view.findViewById<View>(R.id.optSettingsFloatingMic).setOnClickListener {
            val next = !prefs.floatingMicEnabled
            if (next && !Settings.canDrawOverlays(this)) {
                prefs.floatingMicEnabled = true
                Toast.makeText(this, "กรุณาเปิดสิทธิ์ 'แสดงทับแอปอื่น' แล้วกลับมาแตะอีกครั้ง", Toast.LENGTH_LONG).show()
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:$packageName")
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    )
                } catch (_: Exception) {
                }
                refreshMicState()
                return@setOnClickListener
            }
            prefs.floatingMicEnabled = next
            val svc = Intent(this, com.netav.safelauncher.service.FloatingMicService::class.java)
            if (next) {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        startForegroundService(svc)
                    } else {
                        startService(svc)
                    }
                } catch (e: Exception) {
                    CrashLogger.warn(this, "Start FloatingMicService failed", e)
                }
            } else {
                try {
                    stopService(svc)
                } catch (_: Exception) {
                }
            }
            refreshMicState()
        }

        fun bindToggle(rowId: Int, labelId: Int, getVal: () -> Boolean, setVal: (Boolean) -> Unit, onChanged: ((Boolean) -> Unit)? = null) {
            val tv = view.findViewById<TextView>(labelId)
            fun refresh() {
                val on = getVal()
                tv.text = if (on) "ON" else "OFF"
                tv.setTextColor(getColor(if (on) R.color.ev_emerald else R.color.ev_text_muted))
            }
            refresh()
            view.findViewById<View>(rowId).setOnClickListener {
                val next = !getVal()
                setVal(next)
                refresh()
                onChanged?.invoke(next)
            }
        }

        bindToggle(
            R.id.optSettingsTtsReply,
            R.id.txtTtsReplyState,
            { prefs.ttsReplyEnabled },
            { prefs.ttsReplyEnabled = it }
        ) { on ->
            if (!on) com.netav.safelauncher.util.TtsPlayerHelper.stop()
        }
        bindToggle(
            R.id.optSettingsWeather,
            R.id.txtWeatherState,
            { prefs.weatherBadgeEnabled },
            { prefs.weatherBadgeEnabled = it }
        ) { on ->
            if (!on) {
                lastWeatherBadge = ""
                renderLiveLocationLine()
            } else {
                lastGpsSnapshot.let {
                    renderLiveLocationLine()
                }
            }
        }
        bindToggle(
            R.id.optSettingsRainAlert,
            R.id.txtRainAlertState,
            { prefs.rainHeadlightAlertEnabled },
            { prefs.rainHeadlightAlertEnabled = it }
        )
        bindToggle(
            R.id.optSettingsLineReader,
            R.id.txtLineReaderState,
            { prefs.lineReaderEnabled },
            { prefs.lineReaderEnabled = it }
        ) { on ->
            com.netav.safelauncher.service.MediaSessionListenerService.lineReaderEnabled = on
            if (!on) com.netav.safelauncher.service.MediaSessionListenerService.clearLineMessages()
        }
        bindToggle(
            R.id.optSettingsAutoTrip,
            R.id.txtAutoTripState,
            { prefs.autoTripEnabled },
            { prefs.autoTripEnabled = it }
        )
        bindToggle(
            R.id.optSettingsMonthlyCost,
            R.id.txtMonthlyCostState,
            { prefs.monthlyCostEnabled },
            { prefs.monthlyCostEnabled = it }
        )
        bindToggle(
            R.id.optSettingsBatteryAlert,
            R.id.txtBatteryAlertState,
            { prefs.batteryAlertEnabled },
            { prefs.batteryAlertEnabled = it }
        )
        bindToggle(
            R.id.optSettingsChargeDim,
            R.id.txtChargeDimState,
            { prefs.chargeDimEnabled },
            { prefs.chargeDimEnabled = it }
        )
        bindToggle(
            R.id.optSettingsRangeCharger,
            R.id.txtRangeChargerState,
            { prefs.rangeChargerEnabled },
            { prefs.rangeChargerEnabled = it }
        )

        view.findViewById<View>(R.id.optSettingsHealthCheck).setOnClickListener {
            dialog.dismiss()
            runHealthCheck()
        }
        view.findViewById<View>(R.id.optSettingsLogs).setOnClickListener {
            dialog.dismiss()
            SafeDialogs.showLogsDialog(this, prefs)
        }
        view.findViewById<View>(R.id.btnCloseAppSettings).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun openUnifiedHealth(startOnCells: Boolean) {
        if (startOnCells) {
            SafeDialogs.showBatteryHealthDialog(
                this, prefs, repo, allApps,
                onOpenVehicleHealth = { openUnifiedHealth(false) }
            ) { refreshBatterySummary() }
        } else {
            SafeDialogs.showVehicleHealthDialog(this, prefs) {
                openUnifiedHealth(true)
            }
        }
    }

    private fun openSystemOrCarSettings() {
        val pkg = repo.detectCarSettingsPackage(prefs.boundCarSettingsPackage, allApps)
        if (pkg != null) {
            repo.safeLaunchPackage(this, pkg, "เปิดหน้าตั้งค่ารถไม่ได้")
        } else {
            repo.safeOpenSettings(this, Settings.ACTION_SETTINGS)
        }
    }

    private fun showAllAppsDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_all_apps, null)
        view.findViewById<TextView>(R.id.txtAppsDialogTitle).text = "แอปทั้งหมด (${allApps.size})"
        val rv = view.findViewById<RecyclerView>(R.id.dialogAppsRecycler).apply {
            layoutManager = GridLayoutManager(this@MainActivity, prefs.gridColumns)
            itemAnimator = null
            adapter = allAppsAdapter
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        view.findViewById<View>(R.id.btnAppsBatteryIcon).setOnClickListener {
            dialog.dismiss()
            openUnifiedHealth(false)
        }
        view.findViewById<View>(R.id.btnAppsVehicleHealthIcon).setOnClickListener {
            dialog.dismiss()
            openUnifiedHealth(false)
        }
        view.findViewById<View>(R.id.btnAppsSystemSettingsIcon).setOnClickListener {
            dialog.dismiss()
            openSystemOrCarSettings()
        }
        view.findViewById<View>(R.id.btnCloseAppsDialog).setOnClickListener {
            dialog.dismiss()
        }
        rv.requestLayout()
        dialog.show()
    }

    private fun applyExtraDim() {
        val pct = prefs.extraDimPercent
        extraDimOverlay.alpha = SafeLauncherPrefs.dimPercentToAlpha(pct)
        txtDimLabel.text = "$pct%"
        if (::seekHomeDim.isInitialized && seekHomeDim.progress != pct) {
            seekHomeDim.progress = pct
        }
        if (::txtHomeDim.isInitialized) {
            txtHomeDim.text = "$pct%"
        }
    }

    private fun refreshApps() {
        allApps = repo.loadLaunchableApps()
        allAppsAdapter.submitList(allApps)
        txtAppsCount.text = "${allApps.size} แอป • เปิดหน้าต่างย่อย"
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
        val dotColor = when (lastGpsSnapshot.overallStatus) {
            HealthStatus.NORMAL -> "#30D158"
            HealthStatus.WATCH -> "#FF9F0A"
            HealthStatus.LOW -> "#FF453A"
            HealthStatus.UNKNOWN -> null
        }
        setStatusPillWithDot(net, dotColor)
    }

    private fun setStatusPillWithDot(net: String, dotHex: String?) {
        if (dotHex == null) {
            statusPill.text = "$net  •  GPS --"
            return
        }
        val text = "$net  •  GPS ●"
        val span = android.text.SpannableString(text)
        val dotIdx = text.lastIndexOf('●')
        if (dotIdx >= 0) {
            span.setSpan(
                android.text.style.ForegroundColorSpan(android.graphics.Color.parseColor(dotHex)),
                dotIdx,
                dotIdx + 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        statusPill.text = span
    }

    private fun refreshHeroEfficiency() {
        val rate = prefs.getCurrentTariffRate()
        txtHeroTariff.text = String.format(java.util.Locale.US, "%.2f ฿/kWh", rate)
        val records = prefs.getTripRecords()
        val avgEff = com.netav.safelauncher.util.EfficiencyCalculator.averageKmPerKwh(records)
        val unit = prefs.efficiencyUnit
        if (avgEff > 0.0) {
            txtHeroEffValue.text = String.format(java.util.Locale.US, "%.2f", avgEff)
            txtHeroEffUnit.text = "avg km/kWh"
        } else {
            txtHeroEffValue.text = "--"
            txtHeroEffUnit.text = unit.unitSuffix
        }
        refreshTripUi()
    }

    private fun runHealthCheck() {
        val lines = mutableListOf<String>()
        val gpsOk = lastGpsSnapshot.lastLocation != null
        lines.add(if (gpsOk) "✅ GPS: GOOD" else "⚠️ GPS: WAIT/NO FIX")
        val wxBadge = com.netav.safelauncher.util.WeatherHelper.lastBadge
        lines.add(
            when {
                !prefs.weatherBadgeEnabled -> "⏸️ Weather: OFF"
                wxBadge.isNotBlank() -> "✅ Weather: GOOD ($wxBadge)"
                else -> "⚠️ Weather: WAIT"
            }
        )
        val notifOk = com.netav.safelauncher.service.MediaSessionListenerService.isNotificationAccessEnabled(this)
        lines.add(if (notifOk) "✅ Media Title: GOOD" else "⚠️ Media Title: ยังไม่เปิดสิทธิ์")
        lines.add(if (prefs.ttsReplyEnabled) "✅ AI TTS: ON" else "🔇 AI TTS: OFF (เงียบ)")
        val micOverlayOk = !prefs.floatingMicEnabled || Settings.canDrawOverlays(this)
        lines.add(
            when {
                !prefs.floatingMicEnabled -> "⏸️ Floating Mic: OFF"
                micOverlayOk -> "✅ Floating Mic: GOOD"
                else -> "⚠️ Floating Mic: ยังไม่ให้สิทธิ์ทับแอป"
            }
        )
        val dbOk = try {
            val db = com.netav.safelauncher.data.NetaVDatabaseHelper(this)
            db.readableDatabase.rawQuery("SELECT COUNT(*) FROM trips", null).use { c ->
                val count = if (c.moveToFirst()) c.getInt(0) else 0
                lines.add("✅ SQLite DB: GOOD ($count trips)")
            }
            true
        } catch (e: Exception) {
            lines.add("⚠️ SQLite DB: ${e.message}")
            false
        }

        // Read-only OBD2 / ELM327 Bluetooth & latest battery record check
        try {
            val paired = com.netav.safelauncher.obd.Elm327BluetoothClient(this).listPairedDevices()
            val obdMatches = paired.filter { d ->
                val name = d.name.orEmpty().uppercase(Locale.US)
                listOf("OBD", "ELM", "VGATE", "VLINK", "KONNWEI", "CAR").any { name.contains(it) }
            }
            lines.add(
                when {
                    obdMatches.isNotEmpty() -> "✅ OBD2 BT: GOOD (${obdMatches.joinToString { it.name ?: "?" }})"
                    paired.isNotEmpty() -> "⚠️ OBD2 BT: จับคู่ BT ${paired.size} ตัว (ไม่พบชื่อ ELM/OBD)"
                    else -> "⚠️ OBD2 BT: ยังไม่พบอุปกรณ์จับคู่ / BT ปิด"
                }
            )
        } catch (e: Exception) {
            lines.add("⚠️ OBD2 BT: ตรวจไม่ได้ (${e.javaClass.simpleName})")
        }

        val latestBat = prefs.getBatteryHealthRecords().firstOrNull()
        if (latestBat != null) {
            val parts = mutableListOf<String>()
            val low12v = latestBat.aux12vVoltage != null && !latestBat.isReadyOrCharging && latestBat.aux12vVoltage < 12.0
            latestBat.aux12vVoltage?.let { parts.add(String.format(Locale.US, "12V=%.2fV", it)) }
            latestBat.hvSohPercent?.let { parts.add(String.format(Locale.US, "SOH=%.1f%%", it)) }
            latestBat.hvDeltaMv?.let { parts.add("Δ${it}mV") }
            latestBat.hvTempC?.let { parts.add(String.format(Locale.US, "HV=%.1f°C", it)) }
            latestBat.bcuLatencyMs?.let { parts.add("BCU=${it}ms") }
            val tag = if (parts.isNotEmpty()) parts.joinToString(" · ") else "ยังไม่มีค่า"
            lines.add(if (low12v) "⚠️ OBD2 Data: LOW 12V ($tag)" else "✅ OBD2 Data: $tag")
        } else {
            lines.add("⏸️ OBD2 Data: ยังไม่มีบันทึก (รอเสียบ ELM327)")
        }

        if (prefs.apiBaseUrl.isBlank()) {
            lines.add("⚠️ MCP Hub: ยังไม่ตั้งค่า URL")
            val summary = lines.joinToString("\n")
            val overall = if (gpsOk && notifOk && dbOk) "GOOD" else "PARTIAL"
            CrashLogger.info(this, "HealthCheck=$overall | ${lines.joinToString(" ; ")}")
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Health Check · $overall")
                .setMessage(summary)
                .setPositiveButton("ปิด", null)
                .setNeutralButton("ดู Log") { _, _ -> SafeDialogs.showLogsDialog(this, prefs) }
                .show()
            return
        }

        Toast.makeText(this, "กำลังตรวจสุขภาพระบบ & MCP Hub...", Toast.LENGTH_SHORT).show()
        McpHubClient.checkHealth(prefs.apiBaseUrl, prefs.apiKey) { ok, _, msg ->
            runOnUiThread {
                lines.add(if (ok) "✅ MCP Hub: $msg" else "⚠️ MCP Hub: $msg")
                val overall = if (ok && dbOk) "GOOD" else "WARN"
                CrashLogger.info(this, "HealthCheck=$overall | ${lines.joinToString(" ; ")}")
                android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Health Check · $overall")
                    .setMessage(lines.joinToString("\n"))
                    .setPositiveButton("ปิด", null)
                    .setNeutralButton("ดู Log") { _, _ -> SafeDialogs.showLogsDialog(this, prefs) }
                    .show()
            }
        }
    }

    private fun renderLiveLocationLine() {
        val wx = if (prefs.weatherBadgeEnabled && lastWeatherBadge.isNotBlank()) " · $lastWeatherBadge" else ""
        if (lastPlaceText.isNotBlank()) {
            txtLiveLocation.text = "⌖ $lastPlaceText$wx"
            return
        }
        val loc = lastGpsSnapshot.lastLocation
        if (loc != null) {
            val sats = if (lastGpsSnapshot.satellitesUsed > 0) " · ${lastGpsSnapshot.satellitesUsed} ดาว" else ""
            txtLiveLocation.text = String.format(
                Locale.US,
                "⌖ %.4f, %.4f (GPS%s · ออฟไลน์)%s",
                loc.latitude,
                loc.longitude,
                sats,
                wx
            )
        }
    }

    private fun maybeNotifyRainHeadlight() {
        val now = System.currentTimeMillis()
        if (now - prefs.lastRainAlertMs < RAIN_ALERT_COOLDOWN_MS) return
        prefs.lastRainAlertMs = now
        val msg = "ข้างนอกมีฝนตก แนะนำเปิดไฟหน้ารถเพื่อความปลอดภัยครับ"
        CrashLogger.info(this, "Rain headlight reminder triggered (read-only)")
        Toast.makeText(this, "🌧️ $msg", Toast.LENGTH_LONG).show()
        if (prefs.ttsReplyEnabled && prefs.apiBaseUrl.isNotBlank()) {
            McpHubClient.requestTts(
                baseUrl = prefs.apiBaseUrl,
                apiKey = prefs.apiKey,
                text = msg
            ) { b64 ->
                if (!b64.isNullOrBlank()) {
                    runOnUiThread {
                        com.netav.safelauncher.util.TtsPlayerHelper.playBase64Mp3(this, b64)
                    }
                }
            }
        }
    }

    private fun refreshMediaTitle() {
        val info = com.netav.safelauncher.service.MediaSessionListenerService.queryCurrentMedia(this)
        if (info == null) {
            activeMediaPackage = null
            txtMediaTitle.text = if (com.netav.safelauncher.service.MediaSessionListenerService.isNotificationAccessEnabled(this)) {
                "MEDIA"
            } else {
                "MEDIA (แตะเปิดชื่อเพลง)"
            }
            txtMediaTitle.setTextColor(getColor(R.color.ev_text_muted))
            return
        }
        activeMediaPackage = info.sourcePackage
        val icon = if (info.isPlaying) "▶ " else "⏸ "
        val label = if (info.artist.isNotBlank()) "${info.title} · ${info.artist}" else info.title
        txtMediaTitle.text = "$icon$label"
        txtMediaTitle.setTextColor(getColor(if (info.isPlaying) R.color.ev_text_primary else R.color.ev_text_secondary))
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
        } else if (requestCode == REQ_AUDIO) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            CrashLogger.info(this, "Audio permission result: granted=$granted")
            if (granted) {
                startDirectMicToApi()
            } else {
                Toast.makeText(this, "ต้องอนุญาตสิทธิ์ไมโครโฟนเพื่อพูดสั่งงาน", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startVoiceInput() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        startDirectMicToApi()
    }

    private fun startDirectMicToApi() {
        try {
            voiceRecorder.start()
        } catch (e: Exception) {
            CrashLogger.warn(this, "Mic record start failed", e)
            Toast.makeText(this, "เปิดไมค์ไม่ได้: ${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            return
        }

        val view = layoutInflater.inflate(R.layout.dialog_voice_recording, null)
        val txtStatus = view.findViewById<TextView>(R.id.txtVoiceStatus)
        val waveform = view.findViewById<com.netav.safelauncher.ui.VoiceWaveformView>(R.id.voiceWaveformView)
        val dialog = android.app.AlertDialog.Builder(this)
            .setView(view)
            .setCancelable(true)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val vad = com.netav.safelauncher.util.VoiceVadController(System.currentTimeMillis())
        var finished = false
        var tickRunnable: Runnable? = null

        fun stopPolling() {
            tickRunnable?.let { uiHandler.removeCallbacks(it) }
            tickRunnable = null
        }

        fun sendRecordedAudio() {
            if (finished) return
            finished = true
            stopPolling()
            val file = voiceRecorder.stopAndGetFile()
            if (file == null) {
                Toast.makeText(this, "ไม่พบเสียงที่บันทึกไว้ ลองพูดอีกครั้ง", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                return
            }
            txtStatus.text = "กำลังส่งเข้า API..."
            val reqStartMs = System.currentTimeMillis()
            val modelLabel = prefs.apiModel.ifBlank { "default" }
            CrashLogger.ai(this, "→ VOICE sent model=$modelLabel tts=${prefs.ttsReplyEnabled}")
            McpHubClient.sendAudio(
                baseUrl = prefs.apiBaseUrl,
                apiKey = prefs.apiKey,
                model = prefs.apiModel,
                audioFile = file,
                wantTts = prefs.ttsReplyEnabled
            ) { ok, reply, ttsB64 ->
                val elapsedMs = System.currentTimeMillis() - reqStartMs
                val preview = reply.replace("\n", " ").take(140)
                runOnUiThread {
                    dialog.dismiss()
                    CrashLogger.ai(this, "← VOICE ok=$ok ${elapsedMs}ms tts=${!ttsB64.isNullOrBlank()} | $preview")
                    // Execute recognized action directly without blocking modal popup while driving
                    if (ok && reply.isNotBlank()) {
                        val navDest = extractNavigationDestination(reply)
                        if (navDest != null) {
                            launchMapsDestination(navDest)
                        } else {
                            val parsed = VoiceCommandRouter.parse(reply)
                            if (parsed != VoiceAction.UNKNOWN) {
                                handleVoiceCommand(reply)
                            } else if (reply.contains("แผนที่") || reply.contains("แมพ") || reply.contains("นำทาง") || reply.contains("เส้นทาง")) {
                                val mapsPkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
                                repo.safeLaunchPackage(this, mapsPkg, "ไม่พบแอปแผนที่ (เช่น Organic Maps / Waze)")
                            }
                        }
                    }
                    // Speak reply aloud (if enabled) and show auto-dismissing Toast instead of modal dialog
                    if (ok && prefs.ttsReplyEnabled && !ttsB64.isNullOrBlank()) {
                        com.netav.safelauncher.util.TtsPlayerHelper.playBase64Mp3(this, ttsB64)
                    }
                    Toast.makeText(
                        this,
                        if (ok) reply else "Voice API: $reply",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        fun cancelNoSpeech(message: String) {
            if (finished) return
            finished = true
            stopPolling()
            voiceRecorder.stopAndDiscard()
            dialog.dismiss()
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        dialog.setOnCancelListener {
            finished = true
            stopPolling()
            voiceRecorder.stopAndDiscard()
        }
        dialog.setOnDismissListener {
            stopPolling()
            waveform.reset()
        }
        view.findViewById<View>(R.id.btnVoiceCancel).setOnClickListener {
            finished = true
            stopPolling()
            voiceRecorder.stopAndDiscard()
            dialog.dismiss()
        }
        view.findViewById<View>(R.id.btnVoiceSend).setOnClickListener {
            sendRecordedAudio()
        }

        val runner = object : Runnable {
            override fun run() {
                if (finished || !voiceRecorder.isRecording) return
                val amp = voiceRecorder.getMaxAmplitude()
                when (vad.update(System.currentTimeMillis(), amp)) {
                    com.netav.safelauncher.util.VadDecision.CALIBRATING -> {
                        waveform.pushAmplitude(amp, isSpeech = false)
                        txtStatus.text = "กำลังวัดเสียงรบกวน..."
                    }
                    com.netav.safelauncher.util.VadDecision.LISTENING -> {
                        waveform.pushAmplitude(amp, isSpeech = false)
                        txtStatus.text = "กำลังฟัง..."
                    }
                    com.netav.safelauncher.util.VadDecision.SPEECH -> {
                        waveform.pushAmplitude(amp, isSpeech = true)
                        txtStatus.text = "ได้ยินเสียงแล้ว..."
                    }
                    com.netav.safelauncher.util.VadDecision.CANCEL_NO_SPEECH -> {
                        cancelNoSpeech("ไม่ได้ยินเสียงพูด — ปิดการบันทึกแล้ว")
                        return
                    }
                    com.netav.safelauncher.util.VadDecision.AUTO_SEND_SILENCE,
                    com.netav.safelauncher.util.VadDecision.AUTO_SEND_MAX_DURATION -> {
                        sendRecordedAudio()
                        return
                    }
                }
                uiHandler.postDelayed(this, 60L)
            }
        }
        tickRunnable = runner
        dialog.show()
        uiHandler.postDelayed(runner, 80L)
    }

    private fun sendToMcpHub(prompt: String) {
        if (prefs.apiBaseUrl.isBlank()) {
            Toast.makeText(this, "ยังไม่ได้ตั้งค่า MCP Endpoint (กด LOG → ตั้งค่า API Key)", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "กำลังส่งไป MCP Hub: \"$prompt\"", Toast.LENGTH_SHORT).show()
        val reqStartMs = System.currentTimeMillis()
        val modelLabel = prefs.apiModel.ifBlank { "default" }
        CrashLogger.ai(this, "→ MCP query model=$modelLabel tts=${prefs.ttsReplyEnabled} | ${prompt.take(100)}")
        McpHubClient.sendQuery(
            baseUrl = prefs.apiBaseUrl,
            apiKey = prefs.apiKey,
            model = prefs.apiModel,
            prompt = prompt,
            wantTts = prefs.ttsReplyEnabled
        ) { ok, reply, ttsB64 ->
            val elapsedMs = System.currentTimeMillis() - reqStartMs
            val preview = reply.replace("\n", " ").take(140)
            runOnUiThread {
                CrashLogger.ai(this, "← MCP ok=$ok ${elapsedMs}ms tts=${!ttsB64.isNullOrBlank()} | $preview")
                if (ok && prefs.ttsReplyEnabled && !ttsB64.isNullOrBlank()) {
                    com.netav.safelauncher.util.TtsPlayerHelper.playBase64Mp3(this, ttsB64)
                }
                android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(if (ok) "คำตอบจาก MCP Hub" else "MCP Hub")
                    .setMessage(reply)
                    .setNeutralButton(if (prefs.ttsReplyEnabled) "🔇 ปิดเสียง AI" else "🔊 เปิดเสียง AI") { _, _ ->
                        val next = !prefs.ttsReplyEnabled
                        prefs.ttsReplyEnabled = next
                        if (!next) com.netav.safelauncher.util.TtsPlayerHelper.stop()
                        Toast.makeText(
                            this,
                            if (next) "เปิดอ่านคำตอบ AI ออกลำโพงแล้ว" else "ปิดเสียงอ่านคำตอบ AI แล้ว (โหมดเงียบ)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .setPositiveButton("ปิด", null)
                    .setOnDismissListener { com.netav.safelauncher.util.TtsPlayerHelper.stop() }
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

    private fun extractNavigationDestination(text: String): String? {
        val m = Regex("(?:นำทางไป|ไปที่|เปิดเส้นทางไป)\\s*[:：]?\\s*(.+)").find(text.trim()) ?: return null
        val dest = m.groupValues[1].trim().trim('"', '\'', '.', '!', '?', ' ')
        return dest.takeIf { it.length >= 2 }
    }

    private fun launchMapsDestination(destination: String) {
        val mapsPkg = repo.detectMapsPackage(prefs.boundMapsPackage, allApps)
        val savedPin = prefs.findSavedPin(destination)
        val curLoc = lastGpsSnapshot.lastLocation
        val uriCandidates = buildList {
            if (savedPin != null) {
                val labelEnc = android.net.Uri.encode(savedPin.name)
                if (mapsPkg?.contains("organicmaps", ignoreCase = true) == true) {
                    if (curLoc != null) {
                        add(
                            String.format(
                                Locale.US,
                                "om://route?sll=%.6f,%.6f&dll=%.6f,%.6f&daddr=%s&type=vehicle",
                                curLoc.latitude,
                                curLoc.longitude,
                                savedPin.latitude,
                                savedPin.longitude,
                                labelEnc
                            )
                        )
                    } else {
                        add(
                            String.format(
                                Locale.US,
                                "om://route?dll=%.6f,%.6f&daddr=%s&type=vehicle",
                                savedPin.latitude,
                                savedPin.longitude,
                                labelEnc
                            )
                        )
                    }
                }
                add(
                    String.format(
                        Locale.US,
                        "geo:%.6f,%.6f?q=%.6f,%.6f(%s)",
                        savedPin.latitude,
                        savedPin.longitude,
                        savedPin.latitude,
                        savedPin.longitude,
                        labelEnc
                    )
                )
            } else {
                add("geo:0,0?q=${android.net.Uri.encode(destination)}")
            }
        }
        for (uriStr in uriCandidates) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uriStr)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (mapsPkg != null) setPackage(mapsPkg)
                }
                startActivity(intent)
                CrashLogger.info(this, "Nav intent launched: ${savedPin?.name ?: destination} -> ${uriStr.substringBefore('?')}")
                return
            } catch (_: Exception) {
            }
        }
        repo.safeLaunchPackage(this, mapsPkg, "ไม่พบแอปแผนที่สำหรับนำทาง")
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
            VoiceAction.OPEN_BROWSER -> repo.safeOpenBrowser(this, "https://www.google.com", allApps)
            VoiceAction.OPEN_MAINTENANCE -> SafeDialogs.showMaintenanceDialog(this, prefs)
            VoiceAction.OPEN_CHARGER -> {
                val pkg = repo.detectChargerPackage(allApps)
                if (pkg != null) {
                    repo.safeLaunchPackage(this, pkg, "เปิดแอป PugEV ไม่ได้")
                } else {
                    repo.safeOpenUrl(this, "https://pugev.com")
                }
            }
            VoiceAction.OPEN_LINE -> {
                val pkg = repo.detectLinePackage(allApps)
                repo.safeLaunchPackage(this, pkg, "ยังไม่พบแอป LINE ในเครื่อง")
            }
            VoiceAction.MEDIA_PLAY_PAUSE -> MediaControlHelper.sendPlayPause(this)
            VoiceAction.MEDIA_NEXT -> MediaControlHelper.sendNext(this)
            VoiceAction.MEDIA_PREV -> MediaControlHelper.sendPrevious(this)
            VoiceAction.MUTE_AI_TTS -> {
                prefs.ttsReplyEnabled = false
                com.netav.safelauncher.util.TtsPlayerHelper.stop()
                Toast.makeText(this, "🔇 ปิดเสียงอ่านคำตอบ AI แล้ว (โหมดเงียบ)", Toast.LENGTH_SHORT).show()
            }
            VoiceAction.UNMUTE_AI_TTS -> {
                prefs.ttsReplyEnabled = true
                Toast.makeText(this, "🔊 เปิดเสียงอ่านคำตอบ AI ออกลำโพงแล้ว", Toast.LENGTH_SHORT).show()
            }
            VoiceAction.READ_LINE_MESSAGES -> showRecentLineMessagesDialog()
            VoiceAction.SHARE_LOCATION_LINE -> shareCurrentLocationToLine()
            VoiceAction.UNKNOWN -> {
                if (prefs.apiBaseUrl.isNotBlank()) {
                    sendToMcpHub(spoken)
                } else {
                    Toast.makeText(this, "แปลงเสียงได้: \"$spoken\"", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun shareCurrentLocationToLine() {
        val loc = lastGpsSnapshot.lastLocation
        val place = lastPlaceText.ifBlank { "ตำแหน่งปัจจุบัน" }
        val text = if (loc != null) {
            String.format(
                Locale.US,
                "ตอนนี้ผมอยู่ %s\nhttps://maps.google.com/?q=%.6f,%.6f",
                place,
                loc.latitude,
                loc.longitude
            )
        } else {
            "ตอนนี้ยังไม่พบพิกัด GPS ($place)"
        }
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                setPackage("jp.naver.line.android")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(send)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(Intent.createChooser(fallback, "แชร์ตำแหน่ง"))
            } catch (_: Exception) {
                Toast.makeText(this, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showRecentLineMessagesDialog() {
        if (!prefs.lineReaderEnabled) {
            Toast.makeText(this, "เปิด 'อ่านแจ้งเตือน LINE ล่าสุด' ใน SETTING ก่อนครับ", Toast.LENGTH_LONG).show()
            return
        }
        val msgs = com.netav.safelauncher.service.MediaSessionListenerService.getRecentLineMessages()
        val timeFmt = java.text.SimpleDateFormat("HH:mm", Locale.US)
        val body = if (msgs.isEmpty()) {
            "ยังไม่มีข้อความ LINE เข้าล่าสุดครับ"
        } else {
            msgs.take(5).joinToString("\n\n") { m ->
                "[${timeFmt.format(java.util.Date(m.timestampMs))}] ${m.sender}:\n${m.text}"
            }
        }
        val spoken = if (msgs.isEmpty()) {
            "ยังไม่มีข้อความไลน์เข้าครับ"
        } else {
            val latest = msgs.first()
            "ไลน์ล่าสุดจาก ${latest.sender} บอกว่า ${latest.text}"
        }
        if (prefs.ttsReplyEnabled && prefs.apiBaseUrl.isNotBlank()) {
            McpHubClient.requestTts(prefs.apiBaseUrl, prefs.apiKey, spoken) { b64 ->
                if (!b64.isNullOrBlank()) {
                    runOnUiThread { com.netav.safelauncher.util.TtsPlayerHelper.playBase64Mp3(this, b64) }
                }
            }
        }
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ข้อความ LINE ล่าสุด (RAM เท่านั้น)")
            .setMessage(body)
            .setPositiveButton("ปิด", null)
            .setNeutralButton("📍 ส่งพิกัดกลับ") { _, _ -> shareCurrentLocationToLine() }
            .setNegativeButton("ล้าง") { _, _ ->
                com.netav.safelauncher.service.MediaSessionListenerService.clearLineMessages()
                Toast.makeText(this, "ล้างข้อความ LINE ใน RAM แล้ว", Toast.LENGTH_SHORT).show()
            }
            .setOnDismissListener { com.netav.safelauncher.util.TtsPlayerHelper.stop() }
            .show()
    }

    override fun onDestroy() {
        com.netav.safelauncher.service.UsbGpsBridgeService.uiListener = null
        com.netav.safelauncher.util.TtsPlayerHelper.stop()
        super.onDestroy()
    }

    companion object {
        private const val REQ_LOCATION = 1001
        private const val REQ_AUDIO = 1003
        private const val DRIVE_MODE_COOLDOWN_MS = 3000L
        private const val RAIN_ALERT_COOLDOWN_MS = 40L * 60L * 1000L
        private const val REQ_VOICE = 1002
    }
}
