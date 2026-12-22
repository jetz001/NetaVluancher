package com.netav.safelauncher.ui

import android.app.AlertDialog
import android.content.Context
import android.provider.Settings
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.netav.safelauncher.R
import com.netav.safelauncher.obd.Elm327BluetoothClient
import com.netav.safelauncher.data.AppInfo
import com.netav.safelauncher.data.AppRepository
import com.netav.safelauncher.data.BatteryHealthRecord
import com.netav.safelauncher.data.EfficiencyUnit
import com.netav.safelauncher.data.ElectricityTariff
import com.netav.safelauncher.data.HealthStatus
import com.netav.safelauncher.data.MaintenanceEvaluator
import com.netav.safelauncher.data.SafeLauncherPrefs
import com.netav.safelauncher.data.TripEfficiencyRecord
import com.netav.safelauncher.util.BatteryHealthEvaluator
import com.netav.safelauncher.util.CrashLogger
import com.netav.safelauncher.util.EfficiencyCalculator
import com.netav.safelauncher.util.GpsSnapshot
import com.netav.safelauncher.util.GpsSpeedHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SafeDialogs {

    private val shortDate = SimpleDateFormat("dd/MM HH:mm", Locale.US)

    fun showAppPicker(
        context: Context,
        title: String,
        apps: List<AppInfo>,
        onPicked: (AppInfo) -> Unit
    ) {
        if (apps.isEmpty()) {
            Toast.makeText(context, "ไม่พบแอปที่เลือกได้", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = apps.map { "${it.label} (${it.packageName})" }.toTypedArray()
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setItems(labels) { _, which -> onPicked(apps[which]) }
            .setNegativeButton("ยกเลิก", null)
            .show()
    }

    fun showMarginsDialog(
        context: Context,
        prefs: SafeLauncherPrefs,
        onChanged: () -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_margins, null)
        val lblTop = view.findViewById<TextView>(R.id.lblMarginTop)
        val seekTop = view.findViewById<SeekBar>(R.id.seekMarginTop)
        val lblBottom = view.findViewById<TextView>(R.id.lblMarginBottom)
        val seekBottom = view.findViewById<SeekBar>(R.id.seekMarginBottom)
        val lblSide = view.findViewById<TextView>(R.id.lblMarginSide)
        val seekSide = view.findViewById<SeekBar>(R.id.seekMarginSide)
        val lblCols = view.findViewById<TextView>(R.id.lblColumns)
        val seekCols = view.findViewById<SeekBar>(R.id.seekColumns)

        fun refreshLabels() {
            lblTop.text = "ขอบบน: ${prefs.marginTopDp} dp"
            lblBottom.text = "ขอบล่าง (หลบแถบแอร์): ${prefs.marginBottomDp} dp"
            lblSide.text = "ขอบซ้าย/ขวา: ${prefs.marginLeftDp} dp"
            lblCols.text = "จำนวนคอลัมน์ไอคอน: ${prefs.gridColumns}"
        }

        seekTop.progress = prefs.marginTopDp
        seekBottom.progress = prefs.marginBottomDp
        seekSide.progress = prefs.marginLeftDp
        seekCols.progress = (prefs.gridColumns - 3).coerceIn(0, 2)
        refreshLabels()

        val simpleListener = { action: (Int) -> Unit ->
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        action(progress)
                        refreshLabels()
                        onChanged()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            }
        }

        seekTop.setOnSeekBarChangeListener(simpleListener { prefs.marginTopDp = it })
        seekBottom.setOnSeekBarChangeListener(simpleListener { prefs.marginBottomDp = it })
        seekSide.setOnSeekBarChangeListener(simpleListener {
            prefs.marginLeftDp = it
            prefs.marginRightDp = it
        })
        seekCols.setOnSeekBarChangeListener(simpleListener { prefs.gridColumns = it + 3 })

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ปรับขอบจอหลบแถบแอร์")
            .setView(view)
            .setNeutralButton("ค่าเริ่มต้น") { _, _ ->
                prefs.marginTopDp = SafeLauncherPrefs.DEFAULT_MARGIN_TOP_DP
                prefs.marginBottomDp = SafeLauncherPrefs.DEFAULT_MARGIN_BOTTOM_DP
                prefs.marginLeftDp = SafeLauncherPrefs.DEFAULT_MARGIN_SIDE_DP
                prefs.marginRightDp = SafeLauncherPrefs.DEFAULT_MARGIN_SIDE_DP
                prefs.gridColumns = SafeLauncherPrefs.DEFAULT_GRID_COLUMNS
                onChanged()
            }
            .setPositiveButton("เสร็จสิ้น", null)
            .show()
    }

    fun showExtraDimDialog(
        context: Context,
        prefs: SafeLauncherPrefs,
        onChanged: () -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_dim, null)
        val lbl = view.findViewById<TextView>(R.id.lblDimValue)
        val seek = view.findViewById<SeekBar>(R.id.seekExtraDim)

        seek.progress = prefs.extraDimPercent
        lbl.text = "ระดับหรี่แสง: ${prefs.extraDimPercent}%"

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.extraDimPercent = progress
                    lbl.text = "ระดับหรี่แสง: ${prefs.extraDimPercent}%"
                    onChanged()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("หรี่แสงพิเศษ (Extra-Dim)")
            .setView(view)
            .setNeutralButton("ปิด (0%)") { _, _ ->
                prefs.extraDimPercent = 0
                onChanged()
            }
            .setPositiveButton("ตกลง", null)
            .show()
    }

    fun showDrivingModeDialog(
        context: Context,
        prefs: SafeLauncherPrefs,
        repo: AppRepository,
        apps: List<AppInfo>
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_driving_mode, null)
        val btn1 = view.findViewById<Button>(R.id.btnPickDriveApp1)
        val btn2 = view.findViewById<Button>(R.id.btnPickDriveApp2)

        fun refreshLabels() {
            val l1 = repo.getAppLabel(prefs.drivingModeApp1) ?: "ยังไม่เลือก"
            val l2 = repo.getAppLabel(prefs.drivingModeApp2) ?: "ยังไม่เลือก"
            btn1.text = "แอปหลัก: $l1"
            btn2.text = "แอปรอง (ถ้ามี): $l2"
        }
        refreshLabels()

        btn1.setOnClickListener {
            showAppPicker(context, "เลือกแอปหลักของโหมดขับขี่", apps) {
                prefs.drivingModeApp1 = it.packageName
                refreshLabels()
            }
        }
        btn2.setOnClickListener {
            showAppPicker(context, "เลือกแอปรองของโหมดขับขี่", apps) {
                prefs.drivingModeApp2 = it.packageName
                refreshLabels()
            }
        }

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ตั้งค่าโหมดขับขี่")
            .setView(view)
            .setNeutralButton("เปิดเลย") { _, _ ->
                val p1 = prefs.drivingModeApp1 ?: repo.detectMapsPackage(prefs.boundMapsPackage, apps)
                repo.safeLaunchPackage(context, p1, "ยังไม่ได้เลือกแอปสำหรับโหมดขับขี่")
            }
            .setPositiveButton("บันทึก", null)
            .show()
    }

    fun showEfficiencyDialog(
        context: Context,
        prefs: SafeLauncherPrefs
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_efficiency, null)
        val txtSummary = view.findViewById<TextView>(R.id.txtEffSummary)
        val trendChart = view.findViewById<EfficiencyTrendView>(R.id.effTrendChart)
        val spinnerUnit = view.findViewById<Spinner>(R.id.spinnerUnit)
        val spinnerTariff = view.findViewById<Spinner>(R.id.spinnerTariff)
        val edtCustomTariff = view.findViewById<EditText>(R.id.edtCustomTariff)
        val edtCapacity = view.findViewById<EditText>(R.id.edtCapacityKwh)
        val edtSocStart = view.findViewById<EditText>(R.id.edtSocStart)
        val edtSocEnd = view.findViewById<EditText>(R.id.edtSocEnd)
        val edtDist = view.findViewById<EditText>(R.id.edtDistanceKm)
        val btnSave = view.findViewById<Button>(R.id.btnCalcSaveTrip)
        val txtHistory = view.findViewById<TextView>(R.id.txtTripHistory)

        val units = EfficiencyUnit.values()
        spinnerUnit.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            units.map { "${it.label} (${it.unitSuffix})" }
        )
        spinnerUnit.setSelection(units.indexOf(prefs.efficiencyUnit).coerceAtLeast(0))

        val tariffs = ElectricityTariff.DEFAULT_PRESETS
        spinnerTariff.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            tariffs.map {
                if (it.id == "custom") "${it.label} (${prefs.customTariffBahtPerKwh} บาท/kWh)"
                else "${it.label} (${it.bahtPerKwh} บาท/kWh)"
            }
        )
        spinnerTariff.setSelection(tariffs.indexOfFirst { it.id == prefs.selectedTariffId }.coerceAtLeast(0))

        edtCustomTariff.setText(String.format(Locale.US, "%.2f", prefs.customTariffBahtPerKwh))
        edtCapacity.setText(String.format(Locale.US, "%.1f", prefs.batteryCapacityKwh))

        fun refreshHistory() {
            val records = prefs.getTripRecords()
            val selectedUnit = units[spinnerUnit.selectedItemPosition]
            prefs.efficiencyUnit = selectedUnit
            trendChart.setRecords(records, showCost = false)

            if (records.isEmpty()) {
                txtSummary.text = "ยังไม่มีประวัติทริป • ตั้งค่าไฟและบันทึกทริปแรกได้เลย"
                txtHistory.text = ""
                return
            }
            val avgKmPerKwh = EfficiencyCalculator.averageKmPerKwh(records)
            val avgBahtPerKm = EfficiencyCalculator.averageBahtPerKm(records)
            txtSummary.text = String.format(
                Locale.US,
                "เฉลี่ย %.2f km/kWh  •  %.2f บาท/กม. (%d ทริป)",
                avgKmPerKwh,
                avgBahtPerKm,
                records.size
            )
            txtHistory.text = records.take(10).joinToString("\n") { r ->
                val date = shortDate.format(Date(r.timestampMs))
                val valText = EfficiencyCalculator.formatValue(r, selectedUnit)
                String.format(
                    Locale.US,
                    "• [%s] %.0f→%.0f%% • %.1f กม. • %s • %.1f ฿ (%.2f ฿/กม.)",
                    date, r.socStartPercent, r.socEndPercent, r.distanceKm, valText, r.totalCostBaht, r.bahtPerKm
                )
            }
        }
        refreshHistory()

        btnSave.setOnClickListener {
            val socStart = edtSocStart.text.toString().toDoubleOrNull() ?: -1.0
            val socEnd = edtSocEnd.text.toString().toDoubleOrNull() ?: -1.0
            val distKm = edtDist.text.toString().toDoubleOrNull() ?: -1.0
            val error = EfficiencyCalculator.validateInput(socStart, socEnd, distKm)
            if (error != null) {
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val cap = edtCapacity.text.toString().toDoubleOrNull() ?: SafeLauncherPrefs.DEFAULT_BATTERY_CAPACITY_KWH
            val customRate = edtCustomTariff.text.toString().toDoubleOrNull() ?: prefs.customTariffBahtPerKwh
            prefs.batteryCapacityKwh = cap
            prefs.customTariffBahtPerKwh = customRate
            val tariff = tariffs[spinnerTariff.selectedItemPosition]
            prefs.selectedTariffId = tariff.id
            val rate = EfficiencyCalculator.resolveTariffRate(tariff.id, customRate)

            val record = TripEfficiencyRecord(
                timestampMs = System.currentTimeMillis(),
                label = "ทริป",
                socStartPercent = socStart,
                socEndPercent = socEnd,
                distanceKm = distKm,
                batteryCapacityKwh = prefs.batteryCapacityKwh,
                tariffId = tariff.id,
                bahtPerKwh = rate
            )
            prefs.addTripRecord(record)
            edtSocStart.text.clear()
            edtSocEnd.text.clear()
            edtDist.text.clear()
            refreshHistory()
            Toast.makeText(
                context,
                String.format(Locale.US, "บันทึกแล้ว: %.2f บาท (%.2f บาท/กม.)", record.totalCostBaht, record.bahtPerKm),
                Toast.LENGTH_LONG
            ).show()
        }

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ประสิทธิภาพรถ & ค่าไฟฟ้า")
            .setView(view)
            .setNeutralButton("ล้างประวัติ") { _, _ ->
                prefs.clearTripRecords()
                Toast.makeText(context, "ล้างประวัติทริปแล้ว", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("ปิด", null)
            .show()
    }

    fun showBatteryHealthDialog(
        context: Context,
        prefs: SafeLauncherPrefs,
        repo: AppRepository,
        apps: List<AppInfo>,
        onSummaryUpdated: () -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_battery_health, null)
        val btnCarScanner = view.findViewById<Button>(R.id.btnOpenCarScanner)
        val btnReadElm = view.findViewById<Button>(R.id.btnReadElm327)
        val txtPackBanner = view.findViewById<TextView>(R.id.txtPackBanner)
        val matrixView = view.findViewById<BatteryCellMatrixView>(R.id.cellMatrixView)
        val txtSelectedCell = view.findViewById<TextView>(R.id.txtSelectedCell)
        val btnSample = view.findViewById<Button>(R.id.btnLoadSampleCells)
        val btnPaste = view.findViewById<Button>(R.id.btnPasteCells)
        val edt12v = view.findViewById<EditText>(R.id.edt12v)
        val edtSoh = view.findViewById<EditText>(R.id.edtSoh)
        val edtDelta = view.findViewById<EditText>(R.id.edtDeltaMv)
        val edtBcu = view.findViewById<EditText>(R.id.edtBcuMs)
        val chkReady = view.findViewById<CheckBox>(R.id.chkReadyMode)
        val btnSave = view.findViewById<Button>(R.id.btnSaveBatteryRecord)
        val txtHistory = view.findViewById<TextView>(R.id.txtBatteryHistory)

        fun renderCells(cells: List<Double>, isSample: Boolean) {
            matrixView.setCells(cells) { cellNum, voltage, diffMv, status ->
                val badge = BatteryHealthEvaluator.statusLabelThai(status)
                txtSelectedCell.text = String.format(
                    Locale.US,
                    "เซลล์ #%d: %.3f V (ส่วนต่าง %+.0f mV) — %s%s",
                    cellNum,
                    voltage,
                    diffMv,
                    badge,
                    if (isSample) " [ตัวอย่าง]" else ""
                )
            }
            val summary = BatteryHealthEvaluator.summarizePack(cells, isSample)
            if (summary == null) {
                txtPackBanner.text = "แพ็กแบตลูกใหญ่ (1P112S LFP): ยังไม่มีข้อมูลเซลล์จริง"
            } else {
                val tag = if (summary.isSampleData) " [ตัวอย่างจำลอง ไม่ใช่ค่าจริง]" else " [ข้อมูลที่นำเข้า]"
                txtPackBanner.text = String.format(
                    Locale.US,
                    "รวม %d เซลล์%s\nMin %.3f V | Avg %.3f V | Max %.3f V | Δ %d mV\n🟢 %d  •  🟡 %d  •  🔴 %d",
                    summary.cellCount,
                    tag,
                    summary.minV,
                    summary.avgV,
                    summary.maxV,
                    summary.deltaMv,
                    summary.normalCount,
                    summary.watchCount,
                    summary.warningCount
                )
            }
        }

        fun refreshHistory() {
            val list = prefs.getBatteryHealthRecords()
            if (list.isEmpty()) {
                txtHistory.text = "ยังไม่มีประวัติบันทึกสุขภาพแบต"
                return
            }
            txtHistory.text = list.take(8).joinToString("\n") { r ->
                val date = shortDate.format(Date(r.timestampMs))
                val v12Status = BatteryHealthEvaluator.statusLabelThai(
                    BatteryHealthEvaluator.evaluateAux12v(r.aux12vVoltage, r.isReadyOrCharging)
                )
                val parts = mutableListOf<String>()
                if (r.aux12vVoltage != null) parts.add(String.format(Locale.US, "12V: %.2fV (%s)", r.aux12vVoltage, v12Status))
                if (r.hvSohPercent != null) parts.add(String.format(Locale.US, "SOH: %.1f%%", r.hvSohPercent))
                if (r.hvDeltaMv != null) parts.add("Δ${r.hvDeltaMv}mV")
                if (r.bcuLatencyMs != null) parts.add("BCU: ${r.bcuLatencyMs}ms")
                "• [$date] ${parts.joinToString(" | ")}"
            }
        }

        val (savedCells, savedIsSample) = prefs.getSavedCellVoltages()
        renderCells(savedCells, savedIsSample)
        refreshHistory()

        btnCarScanner.setOnClickListener {
            val pkg = repo.detectCarScannerPackage(prefs.boundCarScannerPackage, apps)
            repo.safeLaunchPackage(
                context,
                pkg,
                "ยังไม่พบแอป Car Scanner ELM OBD2 ในเครื่อง (เลือกติดตั้งเพื่อใช้โปรไฟล์ NETA V / Aya)"
            )
        }

        btnReadElm.setOnClickListener {
            val client = Elm327BluetoothClient(context)
            val devices = client.listPairedDevices()
            if (devices.isEmpty()) {
                client.release()
                Toast.makeText(
                    context,
                    "ไม่พบ ELM327 ที่จับคู่ Bluetooth — ไปจับคู่ใน Settings ก่อน",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val names = devices.map { "${it.name ?: "BT Device"} (${it.address})" }.toTypedArray()
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("เลือกหัวอ่าน ELM327 (Read-Only)")
                .setItems(names) { _, which ->
                    val target = devices[which]
                    Toast.makeText(context, "กำลังอ่านค่าจาก ${target.name ?: target.address}...", Toast.LENGTH_SHORT).show()
                    client.readSnapshotOnce(target.address) { snap ->
                        (context as? android.app.Activity)?.runOnUiThread {
                            if (snap.connected) {
                                snap.aux12vVoltage?.let { edt12v.setText(String.format(Locale.US, "%.2f", it)) }
                                snap.bcuLatencyMs?.let { edtBcu.setText(it.toString()) }
                                Toast.makeText(
                                    context,
                                    "อ่านสำเร็จ: 12V=${snap.aux12vVoltage ?: "--"}V | latency=${snap.bcuLatencyMs ?: "--"}ms",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                Toast.makeText(context, snap.statusMessage, Toast.LENGTH_LONG).show()
                            }
                            client.release()
                        } ?: client.release()
                    }
                }
                .setNegativeButton("ยกเลิก") { _, _ -> client.release() }
                .show()
        }

        btnSample.setOnClickListener {
            val sample = BatteryHealthEvaluator.createSample112Cells()
            prefs.saveCellVoltages(sample, isSample = true)
            renderCells(sample, isSample = true)
            onSummaryUpdated()
        }

        btnPaste.setOnClickListener {
            val input = EditText(context).apply {
                hint = "วางค่าแรงดัน เช่น 3.291, 3.289, 3.295 หรือ 3291, 3289"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 3
            }
            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("นำเข้าแรงดันเซลล์ (V หรือ mV)")
                .setView(input)
                .setNegativeButton("ยกเลิก", null)
                .setPositiveButton("นำเข้า") { _, _ ->
                    val parsed = BatteryHealthEvaluator.parseCellVoltages(input.text.toString())
                    if (parsed.isEmpty()) {
                        Toast.makeText(context, "ไม่พบตัวเลขแรงดันที่ถูกต้อง (1.5–4.5V หรือ 1500–4500mV)", Toast.LENGTH_LONG).show()
                    } else {
                        prefs.saveCellVoltages(parsed, isSample = false)
                        renderCells(parsed, isSample = false)
                        onSummaryUpdated()
                    }
                }
                .show()
        }

        btnSave.setOnClickListener {
            val v12 = edt12v.text.toString().toDoubleOrNull()
            val soh = edtSoh.text.toString().toDoubleOrNull()
            val delta = edtDelta.text.toString().toIntOrNull()
            val bcu = edtBcu.text.toString().toIntOrNull()
            if (v12 == null && soh == null && delta == null && bcu == null) {
                Toast.makeText(context, "กรุณากรอกอย่างน้อย 1 ค่า", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.addBatteryHealthRecord(
                BatteryHealthRecord(
                    timestampMs = System.currentTimeMillis(),
                    aux12vVoltage = v12,
                    isReadyOrCharging = chkReady.isChecked,
                    hvSohPercent = soh,
                    hvDeltaMv = delta,
                    hvTempC = null,
                    bcuLatencyMs = bcu
                )
            )
            edt12v.text.clear()
            edtSoh.text.clear()
            edtDelta.text.clear()
            edtBcu.text.clear()
            refreshHistory()
            onSummaryUpdated()
            Toast.makeText(context, "บันทึกผลตรวจสุขภาพแบตแล้ว", Toast.LENGTH_SHORT).show()
        }

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("สุขภาพแบต 12V / HV 112 เซลล์ & BCU")
            .setView(view)
            .setNeutralButton("ล้างข้อมูลเซลล์") { _, _ ->
                prefs.clearCellVoltages()
                renderCells(emptyList(), false)
                onSummaryUpdated()
            }
            .setPositiveButton("ปิด", null)
            .show()
    }

    fun showGpsCheckDialog(
        context: Context,
        gpsHelper: GpsSpeedHelper,
        repo: AppRepository,
        onRequestPermission: () -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_gps_check, null)
        val txtVerdict = view.findViewById<TextView>(R.id.txtGpsVerdict)
        val txtDetails = view.findViewById<TextView>(R.id.txtGpsDetails)
        val btnPerm = view.findViewById<Button>(R.id.btnRequestGpsPerm)
        val btnSettings = view.findViewById<Button>(R.id.btnOpenLocationSettings)

        fun render(s: GpsSnapshot) {
            val icon = when (s.overallStatus) {
                HealthStatus.NORMAL -> "🟢"
                HealthStatus.WATCH -> "🟡"
                HealthStatus.LOW -> "🔴"
                HealthStatus.UNKNOWN -> "⚪"
            }
            txtVerdict.text = "$icon ${s.verdictThai}"
            val locText = s.lastLocation?.let {
                String.format(
                    Locale.US,
                    "Lat/Lon : %.6f, %.6f\nAccuracy: ±%.1f m\nSpeed   : %s\nProvider: %s (%ds ago)",
                    it.latitude,
                    it.longitude,
                    it.accuracy,
                    if (s.speedKmh != null) String.format(Locale.US, "%.1f km/h", s.speedKmh) else "--",
                    it.provider ?: "-",
                    s.lastFixAgeSeconds ?: 0L
                )
            } ?: "Lat/Lon : ยังไม่มีพิกัด"

            txtDetails.text = buildString {
                appendLine("Permission      : ${if (s.permissionGranted) "Granted" else "Denied"}")
                appendLine("GPS_PROVIDER    : ${if (s.gpsProviderPresent) if (s.gpsProviderEnabled) "Present (ON)" else "Present (OFF)" else "Missing"}")
                appendLine("NETWORK_PROVIDER: ${if (s.networkProviderPresent) if (s.networkProviderEnabled) "Present (ON)" else "Present (OFF)" else "Missing"}")
                appendLine("PASSIVE_PROVIDER: ${if (s.passiveProviderPresent) "Present" else "Missing"}")
                appendLine("Satellites      : visible=${s.satellitesVisible}, used=${s.satellitesUsed}, cn0=${String.format(Locale.US, "%.1f", s.avgCn0DbHz)} dB-Hz")
                append(locText)
            }
        }

        val snap = gpsHelper.snapshot()
        render(snap)
        CrashLogger.info(context, "GPS Check: ${snap.verdictThai}")

        btnPerm.setOnClickListener { onRequestPermission() }
        btnSettings.setOnClickListener { repo.safeOpenSettings(context, Settings.ACTION_LOCATION_SOURCE_SETTINGS) }

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ตัวเช็ค GPS ในจอรถจริง")
            .setView(view)
            .setPositiveButton("ปิด", null)
            .show()
    }

    fun showLogsDialog(context: Context, prefs: SafeLauncherPrefs? = null) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_logs, null)
        val txt = view.findViewById<TextView>(R.id.txtLogsContent)
        txt.text = CrashLogger.readLogs(context)

        val builder = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("บันทึกการทำงาน / Crash Log")
            .setView(view)
            .setNeutralButton("ล้าง Log") { _, _ ->
                CrashLogger.clear(context)
                Toast.makeText(context, "ล้าง Log แล้ว", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("ปิด", null)
        if (prefs != null) {
            builder.setNegativeButton("ตั้งค่า API Key") { _, _ ->
                showApiKeyDialog(context, prefs)
            }
        }
        builder.show()
    }

    fun showApiKeyDialog(context: Context, prefs: SafeLauncherPrefs) {
        val container = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (18 * context.resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val info = TextView(context).apply {
            text = "ใส่ API Key หลังติดตั้งแอปได้เอง (เก็บไว้เฉพาะในเครื่องนี้ ไม่ฝังในโค้ด/Git)\nสถานะปัจจุบัน: ${prefs.maskedApiKey()}"
            textSize = 12f
        }
        val edtBaseUrl = EditText(context).apply {
            hint = "Endpoint URL (เช่น https://generativelanguage.googleapis.com)"
            setText(prefs.apiBaseUrl)
            isSingleLine = true
        }
        val edtModel = EditText(context).apply {
            hint = "Model (ไม่บังคับ)"
            setText(prefs.apiModel)
            isSingleLine = true
        }
        val edtKey = EditText(context).apply {
            hint = "วาง API Key ใหม่ (เว้นว่างถ้าไม่ต้องการเปลี่ยน)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }

        val chkWake = CheckBox(context).apply {
            text = "เปิดเตรียมโหมด Wake-Word (Default: OFF • ประมวลผลในเครื่องเท่านั้น)"
            isChecked = prefs.wakeWordEnabled
        }
        val edtWakePhrase = EditText(context).apply {
            hint = "คำปลุก (เช่น เนต้าวี)"
            setText(prefs.wakeWordPhrase)
            isSingleLine = true
        }

        container.addView(info)
        container.addView(edtBaseUrl)
        container.addView(edtModel)
        container.addView(edtKey)
        container.addView(chkWake)
        container.addView(edtWakePhrase)

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ตั้งค่า API / Harness & Wake-Word")
            .setView(container)
            .setNeutralButton("ลบ Key") { _, _ ->
                prefs.apiKey = ""
                CrashLogger.info(context, "User cleared local API key")
                Toast.makeText(context, "ลบ API Key ในเครื่องแล้ว", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("ยกเลิก", null)
            .setPositiveButton("บันทึก") { _, _ ->
                prefs.apiBaseUrl = edtBaseUrl.text.toString()
                prefs.apiModel = edtModel.text.toString()
                val newKey = edtKey.text.toString().trim()
                if (newKey.isNotEmpty()) {
                    prefs.apiKey = newKey
                }
                prefs.wakeWordEnabled = chkWake.isChecked
                prefs.wakeWordPhrase = edtWakePhrase.text.toString()
                CrashLogger.info(context, "Saved local API/Wake settings (hasKey=${prefs.apiKey.isNotEmpty()}, wake=${prefs.wakeWordEnabled})")
                Toast.makeText(context, "บันทึกแล้ว (${prefs.maskedApiKey()} | Wake=${if (prefs.wakeWordEnabled) "ON" else "OFF"})", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    fun showMaintenanceDialog(context: Context, prefs: SafeLauncherPrefs) {
        val now = System.currentTimeMillis()
        val items = MaintenanceEvaluator.DEFAULT_ITEMS.map {
            it.copy(lastDoneMs = prefs.getMaintenanceLastDone(it.id))
        }
        val labels = items.map { item ->
            val daysLeft = MaintenanceEvaluator.daysRemaining(item, now)
            val icon = when (MaintenanceEvaluator.evaluateStatus(daysLeft)) {
                HealthStatus.NORMAL -> "🟢"
                HealthStatus.WATCH -> "🟡"
                HealthStatus.LOW -> "🔴"
                HealthStatus.UNKNOWN -> "⚪"
            }
            val dueText = if (daysLeft == null) "ยังไม่เคยบันทึก" else if (daysLeft <= 0) "เกินกำหนด ${-daysLeft} วัน" else "อีก $daysLeft วัน"
            "$icon ${item.title} — $dueText"
        }.toTypedArray()

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ดูแลรถ & LFP Balance (แตะเพื่อบันทึกทำแล้ววันนี้)")
            .setItems(labels) { _, which ->
                val picked = items[which]
                prefs.markMaintenanceDoneNow(picked.id)
                CrashLogger.info(context, "Maintenance logged: ${picked.id}")
                Toast.makeText(context, "บันทึกแล้ว: ${picked.title} (วันนี้)", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("ปิด", null)
            .show()
    }
}
