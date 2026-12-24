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
        onOpenVehicleHealth: (() -> Unit)? = null,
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
        val btnToggleManual = view.findViewById<Button>(R.id.btnToggleManualBattery)
        val manualForm = view.findViewById<View>(R.id.layoutManualBatteryForm)
        btnToggleManual.setOnClickListener {
            val show = manualForm.visibility != View.VISIBLE
            manualForm.visibility = if (show) View.VISIBLE else View.GONE
            btnToggleManual.text = if (show) "ซ่อนช่องกรอกค่าเอง ▴" else "กรอก / แก้ไขค่าด้วยตัวเอง ▾"
        }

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
            val obdPaired = devices.filter {
                val n = (it.name ?: "").uppercase()
                n.contains("OBD") || n.contains("ELM") || n.contains("VGATE") || n.contains("VLINK") || n.contains("V-LINK") || n.contains("ICAR")
            }
            val options = mutableListOf<String>()
            devices.forEach { options.add("${it.name ?: "BT Device"} (${it.address})") }
            options.add("🔎 สแกน & จับคู่ OBD2 อัตโนมัติ (PIN 1234)")
            if (obdPaired.isNotEmpty()) {
                options.add("🧪 สแกน BMS Mode 22 (Read-Only) จาก ${obdPaired.first().name ?: "OBD2"}")
            }

            AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(if (obdPaired.isNotEmpty()) "เลือกหัวอ่าน ELM327 (Read-Only)" else "จับคู่ / เลือกหัวอ่าน ELM327")
                .setItems(options.toTypedArray()) { _, which ->
                    if (obdPaired.isNotEmpty() && which == devices.size + 1) {
                        val target = obdPaired.first()
                        Toast.makeText(context, "กำลังสแกน BMS เชิงลึก Read-Only (รอ ~20 วิ)...", Toast.LENGTH_LONG).show()
                        client.probeBmsMode22ReadOnly(
                            target.address,
                            onProgress = { msg ->
                                (context as? android.app.Activity)?.runOnUiThread {
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onComplete = { hits ->
                                (context as? android.app.Activity)?.runOnUiThread {
                                    val body = if (hits.isEmpty()) {
                                        "ไม่พบ PID เพิ่มเติมในรอบนี้"
                                    } else {
                                        hits.joinToString("\n")
                                    }
                                    AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                        .setTitle("ผลสแกน BMS เชิงลึก (${hits.size} รายการ)")
                                        .setMessage(body)
                                        .setPositiveButton("ปิด", null)
                                        .show()
                                    client.release()
                                } ?: client.release()
                            }
                        )
                        return@setItems
                    }
                    if (which == devices.size) {
                        client.scanAndPairObd2(
                            pin = "1234",
                            onStatus = { msg ->
                                (context as? android.app.Activity)?.runOnUiThread {
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onPaired = { paired ->
                                (context as? android.app.Activity)?.runOnUiThread {
                                    if (paired != null) {
                                        client.readSnapshotOnce(paired.address) { snap ->
                                            (context as? android.app.Activity)?.runOnUiThread {
                                                if (snap.connected) {
                                                    snap.aux12vVoltage?.let { edt12v.setText(String.format(Locale.US, "%.2f", it)) }
                                                    snap.bcuLatencyMs?.let { edtBcu.setText(it.toString()) }
                                                    prefs.addBatteryHealthRecord(
                                                        BatteryHealthRecord(
                                                            timestampMs = System.currentTimeMillis(),
                                                            aux12vVoltage = snap.aux12vVoltage,
                                                            isReadyOrCharging = chkReady.isChecked,
                                                            hvSohPercent = null,
                                                            hvDeltaMv = null,
                                                            hvTempC = null,
                                                            bcuLatencyMs = snap.bcuLatencyMs,
                                                            notes = "ELM327 ${snap.deviceName}"
                                                        )
                                                    )
                                                    refreshHistory()
                                                    onSummaryUpdated()
                                                    Toast.makeText(
                                                        context,
                                                        "เชื่อมต่อสำเร็จ! 12V=${snap.aux12vVoltage ?: "--"}V | latency=${snap.bcuLatencyMs ?: "--"}ms",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                } else {
                                                    Toast.makeText(context, snap.statusMessage, Toast.LENGTH_LONG).show()
                                                }
                                                client.release()
                                            } ?: client.release()
                                        }
                                    } else {
                                        client.release()
                                    }
                                }
                            }
                        )
                        return@setItems
                    }
                    val target = devices[which]
                    Toast.makeText(context, "กำลังอ่านค่าจาก ${target.name ?: target.address}...", Toast.LENGTH_SHORT).show()
                    client.readSnapshotOnce(target.address) { snap ->
                        (context as? android.app.Activity)?.runOnUiThread {
                            if (snap.connected) {
                                snap.aux12vVoltage?.let { edt12v.setText(String.format(Locale.US, "%.2f", it)) }
                                snap.bcuLatencyMs?.let { edtBcu.setText(it.toString()) }
                                prefs.addBatteryHealthRecord(
                                    BatteryHealthRecord(
                                        timestampMs = System.currentTimeMillis(),
                                        aux12vVoltage = snap.aux12vVoltage,
                                        isReadyOrCharging = chkReady.isChecked,
                                        hvSohPercent = null,
                                        hvDeltaMv = null,
                                        hvTempC = null,
                                        bcuLatencyMs = snap.bcuLatencyMs,
                                        notes = "ELM327 ${snap.deviceName}"
                                    )
                                )
                                refreshHistory()
                                onSummaryUpdated()
                                Toast.makeText(
                                    context,
                                    "อ่านและบันทึกแล้ว: SOC=${snap.hvSocPercent ?: "--"}% | 12V=${snap.aux12vVoltage ?: "--"}V | latency=${snap.bcuLatencyMs ?: "--"}ms",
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

        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        view.findViewById<View>(R.id.btnBatTabVehicle)?.setOnClickListener {
            dialog.dismiss()
            onOpenVehicleHealth?.invoke()
        }
        view.findViewById<View>(R.id.btnBatClearCells)?.setOnClickListener {
            prefs.clearCellVoltages()
            renderCells(emptyList(), false)
            onSummaryUpdated()
        }
        view.findViewById<View>(R.id.btnBatClose)?.setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showGpsCheckDialog(
        context: Context,
        gpsHelper: GpsSpeedHelper,
        repo: AppRepository,
        usbOverrideSnapshot: GpsSnapshot? = null,
        onRequestPermission: () -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_gps_check, null)
        val txtVerdict = view.findViewById<TextView>(R.id.txtGpsVerdict)
        val txtDetails = view.findViewById<TextView>(R.id.txtGpsDetails)
        val btnPerm = view.findViewById<Button>(R.id.btnRequestGpsPerm)
        val btnSettings = view.findViewById<Button>(R.id.btnOpenLocationSettings)
        val btnClose = view.findViewById<Button>(R.id.btnCloseGpsDialog)

        fun render(s: GpsSnapshot, isUsb: Boolean) {
            val dotColor = when (s.overallStatus) {
                HealthStatus.NORMAL -> "#30D158"
                HealthStatus.WATCH -> "#FF9F0A"
                HealthStatus.LOW -> "#FF453A"
                HealthStatus.UNKNOWN -> "#8B949E"
            }
            txtVerdict.text = "● ${s.verdictThai}"
            txtVerdict.setTextColor(android.graphics.Color.parseColor(dotColor))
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
                appendLine("Source          : ${if (isUsb) "VK-162 USB GPS (1546:01a7)" else "Internal LocationManager"}")
                appendLine("Permission      : ${if (s.permissionGranted || isUsb) "Granted" else "Denied"}")
                appendLine("GPS_PROVIDER    : ${if (s.gpsProviderPresent) if (s.gpsProviderEnabled) "Present (ON)" else "Present (OFF)" else "Missing"}")
                appendLine("NETWORK_PROVIDER: ${if (s.networkProviderPresent) if (s.networkProviderEnabled) "Present (ON)" else "Present (OFF)" else "Missing"}")
                appendLine("Satellites      : used=${s.satellitesUsed}${if (!isUsb) ", visible=${s.satellitesVisible}" else ""}")
                append(locText)
            }
        }

        val isUsb = usbOverrideSnapshot?.lastLocation != null
        val snap = if (isUsb) usbOverrideSnapshot!! else gpsHelper.snapshot()
        render(snap, isUsb)
        CrashLogger.info(context, "GPS Check (${if (isUsb) "USB" else "Internal"}): ${snap.verdictThai}")

        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnPerm.setOnClickListener { onRequestPermission() }
        btnSettings.setOnClickListener { repo.safeOpenSettings(context, Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.show()
    }

    fun showLogsDialog(context: Context, prefs: SafeLauncherPrefs? = null) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_logs, null)
        val txt = view.findViewById<TextView>(R.id.txtLogsContent)
        var currentFilter = "ALL"

        fun render() {
            txt.text = CrashLogger.readLogs(context, currentFilter)
        }
        render()

        val filterRow = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            val pad = (8 * context.resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }
        fun addFilterBtn(label: String, key: String) {
            val btn = TextView(context).apply {
                text = label
                textSize = 12f
                setPadding(24, 14, 24, 14)
                setTextColor(0xFFE6EDF3.toInt())
                setOnClickListener {
                    currentFilter = key
                    render()
                }
            }
            filterRow.addView(btn)
        }
        addFilterBtn("ทั้งหมด", "ALL")
        addFilterBtn("AI / MCP", "AI/MCP")
        addFilterBtn("เตือน/พัง", "ERR")

        val wrapper = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(filterRow)
            addView(view)
        }

        val builder = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("บันทึกการทำงาน · AI/MCP · Crash Log")
            .setView(wrapper)
            .setNeutralButton("ล้าง Log") { _, _ ->
                CrashLogger.clear(context)
                Toast.makeText(context, "ล้าง Log แล้ว", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("คัดลอก") { _, _ ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("NetaV Logs", CrashLogger.readLogs(context, currentFilter))
                cm?.setPrimaryClip(clip)
                Toast.makeText(context, "คัดลอก Log ($currentFilter) แล้ว", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("ปิด", null)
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
            hint = "Endpoint URL (คั่นหลายตัวด้วย , เพื่อทำ fallback)"
            setText(prefs.apiBaseUrl)
            isSingleLine = true
        }
        val edtModel = EditText(context).apply {
            hint = "Model (ไม่บังคับ)"
            setText(prefs.apiModel)
            isSingleLine = true
        }
        val modelPresets = arrayOf(
            "google/gemini-2.5-flash-lite (OpenRouter · เร็ว/ประหยัด)",
            "meta-llama/llama-3.3-70b-instruct:free (OpenRouter · ฟรี)",
            "qwen/qwen-2.5-72b-instruct:free (OpenRouter · ฟรี/ไทยดี)",
            "mistralai/mistral-small-3.1-24b-instruct:free (OpenRouter · ฟรี)",
            "gemini-2.5-flash-lite (Google Direct · ฟรี)",
            "gemini-2.5-flash (Google Direct · แม่นสุด)"
        )
        val modelIds = arrayOf(
            "google/gemini-2.5-flash-lite",
            "meta-llama/llama-3.3-70b-instruct:free",
            "qwen/qwen-2.5-72b-instruct:free",
            "mistralai/mistral-small-3.1-24b-instruct:free",
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash"
        )
        val btnPickModel = Button(context).apply {
            text = "เลือกโมเดลแนะนำ (OpenRouter / Gemini)"
            setOnClickListener {
                AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("เลือกโมเดลหลัก")
                    .setItems(modelPresets) { _, which ->
                        edtModel.setText(modelIds[which])
                    }
                    .setNegativeButton("ปิด", null)
                    .show()
            }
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
        val chkFloatingMic = CheckBox(context).apply {
            text = "ปุ่มไมค์ลอยจางๆ ทับแอปอื่น (ลากย้ายได้ • Default: OFF)"
            isChecked = prefs.floatingMicEnabled
        }

        container.addView(info)
        container.addView(edtBaseUrl)
        container.addView(edtModel)
        container.addView(btnPickModel)
        container.addView(edtKey)
        container.addView(chkWake)
        container.addView(edtWakePhrase)
        container.addView(chkFloatingMic)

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
                prefs.floatingMicEnabled = chkFloatingMic.isChecked
                if (chkFloatingMic.isChecked) {
                    if (Settings.canDrawOverlays(context)) {
                        try {
                            val svc = android.content.Intent(context, com.netav.safelauncher.service.FloatingMicService::class.java)
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                context.startForegroundService(svc)
                            } else {
                                context.startService(svc)
                            }
                        } catch (e: Exception) {
                            CrashLogger.warn(context, "Start FloatingMicService failed", e)
                        }
                    } else {
                        Toast.makeText(context, "กรุณาเปิดสิทธิ์ 'แสดงทับแอปอื่น' ให้ NetaV Launcher", Toast.LENGTH_LONG).show()
                        try {
                            val perm = android.content.Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                            context.startActivity(perm)
                        } catch (_: Exception) {
                        }
                    }
                } else {
                    try {
                        context.stopService(android.content.Intent(context, com.netav.safelauncher.service.FloatingMicService::class.java))
                    } catch (_: Exception) {
                    }
                }
                CrashLogger.info(context, "Saved local API/Wake/Mic settings (hasKey=${prefs.apiKey.isNotEmpty()}, wake=${prefs.wakeWordEnabled}, mic=${prefs.floatingMicEnabled})")
                Toast.makeText(context, "บันทึกแล้ว (${prefs.maskedApiKey()} | Mic=${if (prefs.floatingMicEnabled) "ON" else "OFF"})", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    fun showMaintenanceDialog(context: Context, prefs: SafeLauncherPrefs) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_maintenance, null)
        val remindersBox = view.findViewById<android.widget.LinearLayout>(R.id.maintRemindersContainer)
        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        fun renderReminders() {
            remindersBox.removeAllViews()
            val now = System.currentTimeMillis()
            val d = context.resources.displayMetrics.density
            MaintenanceEvaluator.DEFAULT_ITEMS.forEach { base ->
                val item = base.copy(lastDoneMs = prefs.getMaintenanceLastDone(base.id))
                val daysLeft = MaintenanceEvaluator.daysRemaining(item, now)
                val icon = when (MaintenanceEvaluator.evaluateStatus(daysLeft)) {
                    HealthStatus.NORMAL -> "🟢"
                    HealthStatus.WATCH -> "🟡"
                    HealthStatus.LOW -> "🔴"
                    HealthStatus.UNKNOWN -> "⚪"
                }
                val dueText = when {
                    daysLeft == null -> "ยังไม่เคยบันทึก"
                    daysLeft <= 0 -> "เกินกำหนด ${-daysLeft} วัน"
                    else -> "อีก $daysLeft วัน"
                }
                val row = TextView(context).apply {
                    text = "$icon ${item.title} — $dueText"
                    setTextColor(android.graphics.Color.parseColor("#E6EDF3"))
                    textSize = 13f
                    setBackgroundResource(R.drawable.bg_tile_slate)
                    setPadding((12 * d).toInt(), (9 * d).toInt(), (12 * d).toInt(), (9 * d).toInt())
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (6 * d).toInt() }
                    setOnClickListener {
                        prefs.markMaintenanceDoneNow(item.id)
                        CrashLogger.info(context, "Maintenance logged: ${item.id}")
                        Toast.makeText(context, "บันทึกแล้ว: ${item.title} (วันนี้)", Toast.LENGTH_SHORT).show()
                        renderReminders()
                    }
                }
                remindersBox.addView(row)
            }
        }
        renderReminders()

        val checklist = listOf(
            view.findViewById<CheckBox>(R.id.chkSusp) to "ตรวจช่วงล่าง",
            view.findViewById<CheckBox>(R.id.chkBrake) to "ตรวจผ้าเบรก+คาลิปเปอร์",
            view.findViewById<CheckBox>(R.id.chkTire) to "เปลี่ยน/สลับยาง",
            view.findViewById<CheckBox>(R.id.chkWiper) to "ใบปัดน้ำฝน",
            view.findViewById<CheckBox>(R.id.chkAcCheck) to "ตรวจแอร์/กรองแอร์",
            view.findViewById<CheckBox>(R.id.chkCondenser) to "ล้างแผงคอนเดนเซอร์",
            view.findViewById<CheckBox>(R.id.chkEvap) to "ล้างตู้แอร์+ท่อน้ำทิ้ง",
            view.findViewById<CheckBox>(R.id.chk12vCheck) to "ตรวจแบต 12V",
            view.findViewById<CheckBox>(R.id.chk12vReplace) to "เปลี่ยนแบต 12V",
            view.findViewById<CheckBox>(R.id.chkChargePort) to "ทำความสะอาดพอร์ตชาร์จ",
            view.findViewById<CheckBox>(R.id.chkHvUnderbody) to "ตรวจใต้ท้องแบต+สาย HV",
            view.findViewById<CheckBox>(R.id.chkLfpBalance) to "ชาร์จเต็ม 100% (LFP Balance)"
        )

        val edtCustom = view.findViewById<EditText>(R.id.edtMaintCustomItem)
        val edtPart = view.findViewById<EditText>(R.id.edtMaintPartCost)
        val edtLabor = view.findViewById<EditText>(R.id.edtMaintLaborCost)
        val edtShop = view.findViewById<EditText>(R.id.edtMaintShop)
        val edtNote = view.findViewById<EditText>(R.id.edtMaintNote)
        val txtTotal = view.findViewById<TextView>(R.id.txtMaintTotalCost)
        val txtHistory = view.findViewById<TextView>(R.id.txtMaintHistory)

        fun updateTotal() {
            val total = (edtPart.text.toString().toDoubleOrNull() ?: 0.0) +
                (edtLabor.text.toString().toDoubleOrNull() ?: 0.0)
            txtTotal.text = String.format(Locale.US, "รวม %,.0f ฿", total)
        }
        val costWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { updateTotal() }
        }
        edtPart.addTextChangedListener(costWatcher)
        edtLabor.addTextChangedListener(costWatcher)

        val chips = listOf(
            R.id.chipHeadlight to "ไฟหน้า",
            R.id.chipBulb to "หลอดไฟ",
            R.id.chipShock to "โช้คอัพ",
            R.id.chipBallJoint to "ลูกหมาก",
            R.id.chipPad to "ผ้าเบรก"
        )
        chips.forEach { (id, label) ->
            view.findViewById<View>(id).setOnClickListener {
                edtCustom.setText(label)
                edtCustom.setSelection(label.length)
            }
        }

        fun renderHistory() {
            val logs = prefs.getMaintenanceLogs()
            if (logs.isEmpty()) {
                txtHistory.text = "ยังไม่มีประวัติการซ่อม/ดูแลรถ"
                return
            }
            txtHistory.text = logs.take(6).joinToString("\n") { e ->
                val d = shortDate.format(Date(e.timestampMs))
                val costStr = if (e.totalBaht > 0) String.format(Locale.US, " • %,.0f ฿", e.totalBaht) else ""
                val shopStr = if (e.shopOrDiy.isNotBlank()) " (${e.shopOrDiy})" else ""
                "• [$d] ${e.summary}$costStr$shopStr"
            }
        }
        renderHistory()

        view.findViewById<View>(R.id.btnSaveMaintLog).setOnClickListener {
            val picked = checklist.filter { it.first.isChecked }.map { it.second }.toMutableList()
            val custom = edtCustom.text.toString().trim()
            if (custom.isNotEmpty()) picked.add(custom)
            val total = (edtPart.text.toString().toDoubleOrNull() ?: 0.0) +
                (edtLabor.text.toString().toDoubleOrNull() ?: 0.0)
            if (picked.isEmpty() && total <= 0.0) {
                Toast.makeText(context, "ติ๊กอย่างน้อย 1 รายการ หรือกรอกรายการ/ราคา", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.addMaintenanceLog(
                SafeLauncherPrefs.MaintenanceLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    summary = picked.ifEmpty { listOf("ค่าใช้จ่ายดูแลรถ") }.joinToString(", "),
                    totalBaht = total,
                    shopOrDiy = edtShop.text.toString().trim(),
                    note = edtNote.text.toString().trim()
                )
            )
            if (view.findViewById<CheckBox>(R.id.chkLfpBalance).isChecked) {
                prefs.markMaintenanceDoneNow("lfp_balance")
                renderReminders()
            }
            checklist.forEach { it.first.isChecked = false }
            edtCustom.text.clear()
            edtPart.text.clear()
            edtLabor.text.clear()
            edtShop.text.clear()
            edtNote.text.clear()
            updateTotal()
            renderHistory()
            Toast.makeText(context, "บันทึกประวัติซ่อมบำรุงแล้ว", Toast.LENGTH_SHORT).show()
        }

        view.findViewById<View>(R.id.btnCloseMaintDialog).setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    fun showVehicleHealthDialog(
        context: Context,
        prefs: SafeLauncherPrefs,
        onOpenBatteryCells: (() -> Unit)? = null
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_vehicle_health, null)
        val txtBanner = view.findViewById<TextView>(R.id.txtVehStatusBanner)
        val txtSoc = view.findViewById<TextView>(R.id.txtVehSoc)
        val txt12v = view.findViewById<TextView>(R.id.txtVeh12v)
        val txtPackV = view.findViewById<TextView>(R.id.txtVehPackV)
        val txtBcuMs = view.findViewById<TextView>(R.id.txtVehBcuMs)
        val btnTabCells = view.findViewById<View>(R.id.btnVehTabCells)
        val btnReadNow = view.findViewById<Button>(R.id.btnVehReadNow)
        val btnProbe = view.findViewById<Button>(R.id.btnVehProbeBms)
        val btnClose = view.findViewById<Button>(R.id.btnVehClose)

        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Immediately hydrate KPI cards from the latest saved DB/prefs record so it never opens blank
        val latest = prefs.getBatteryHealthRecords().firstOrNull()
        if (latest != null) {
            val socFromNotes = Regex("""SOC=(\d{1,3})%""").find(latest.notes)?.groupValues?.get(1)
            val packFromNotes = Regex("""PackV=([\d.]+)V""").find(latest.notes)?.groupValues?.get(1)
            val rangeFromNotes = Regex("""Range=([\d.]+)km""").find(latest.notes)?.groupValues?.get(1)
            if (socFromNotes != null) txtSoc.text = "$socFromNotes%"
            if (latest.aux12vVoltage != null) txt12v.text = String.format(Locale.US, "%.2f V", latest.aux12vVoltage)
            if (packFromNotes != null) txtPackV.text = "$packFromNotes V"
            if (latest.bcuLatencyMs != null) txtBcuMs.text = "${latest.bcuLatencyMs} ms"
            val v12Status = BatteryHealthEvaluator.statusLabelThai(
                BatteryHealthEvaluator.evaluateAux12v(latest.aux12vVoltage, latest.isReadyOrCharging)
            )
            txtBanner.text = buildString {
                appendLine("บันทึกล่าสุด : ${shortDate.format(Date(latest.timestampMs))} (จากฐานข้อมูล)")
                append("12V : $v12Status${rangeFromNotes?.let { "  ·  Range: $it km" } ?: ""}")
            }
        }

        btnTabCells.setOnClickListener {
            dialog.dismiss()
            onOpenBatteryCells?.invoke()
        }

        fun pickObdAddress(client: Elm327BluetoothClient): android.bluetooth.BluetoothDevice? {
            val paired = client.listPairedDevices()
            return paired.firstOrNull {
                val n = (it.name ?: "").uppercase()
                n.contains("OBD") || n.contains("ELM") || n.contains("VGATE") || n.contains("VLINK") || n.contains("V-LINK") || n.contains("ICAR")
            } ?: paired.firstOrNull()
        }

        btnReadNow.setOnClickListener {
            val client = Elm327BluetoothClient(context)
            val dev = pickObdAddress(client)
            if (dev == null) {
                Toast.makeText(context, "ยังไม่พบ OBD2 ที่จับคู่ไว้ (จับคู่ได้ในแท็บ แบต HV 112 เซลล์)", Toast.LENGTH_LONG).show()
                client.release()
                return@setOnClickListener
            }
            txtBanner.text = "กำลังอ่านค่าสดจาก ${dev.name ?: dev.address} (7E4/7EA Read-Only)..."
            client.readSnapshotOnce(dev.address) { snap ->
                (context as? android.app.Activity)?.runOnUiThread {
                    if (snap.connected) {
                        txtSoc.text = snap.hvSocPercent?.let { "$it%" } ?: "--%"
                        txt12v.text = snap.aux12vVoltage?.let { String.format(Locale.US, "%.2f V", it) } ?: "-- V"
                        txtPackV.text = snap.packVoltageV?.let { String.format(Locale.US, "%.1f V", it) } ?: "-- V"
                        txtBcuMs.text = snap.bcuLatencyMs?.let { "$it ms" } ?: "-- ms"
                        val v12Status = BatteryHealthEvaluator.statusLabelThai(
                            BatteryHealthEvaluator.evaluateAux12v(snap.aux12vVoltage, true)
                        )
                        txtBanner.text = buildString {
                            appendLine("ECU   : ${snap.ecuPartNumber ?: "S11-2108010BA"} · SW ${snap.ecuSwVersion ?: "--"}")
                            appendLine("Range : ${snap.estRangeKm?.let { String.format(Locale.US, "%.0f km", it) } ?: "--"} (220114 ✓)  ·  12V: $v12Status")
                            append("Clock : ${snap.ecuClock ?: "--"} (22F020 ✓)")
                        }
                        prefs.addBatteryHealthRecord(
                            record = BatteryHealthRecord(
                                timestampMs = System.currentTimeMillis(),
                                aux12vVoltage = snap.aux12vVoltage,
                                isReadyOrCharging = true,
                                hvSohPercent = null,
                                hvDeltaMv = null,
                                hvTempC = snap.ecuTempC?.toDouble(),
                                bcuLatencyMs = snap.bcuLatencyMs,
                                notes = "ELM327 SOC=${snap.hvSocPercent ?: "--"}% Range=${snap.estRangeKm?.let { String.format(Locale.US, "%.1f", it) } ?: "--"}km PackV=${snap.packVoltageV ?: "--"}V"
                            ),
                            source = "obd2_elm327",
                            hvPackVoltage = snap.packVoltageV
                        )
                    } else {
                        txtBanner.text = snap.statusMessage
                    }
                    client.release()
                } ?: client.release()
            }
        }

        btnProbe.setOnClickListener {
            val client = Elm327BluetoothClient(context)
            val dev = pickObdAddress(client)
            if (dev == null) {
                Toast.makeText(context, "ยังไม่พบ OBD2 ที่จับคู่ไว้", Toast.LENGTH_LONG).show()
                client.release()
                return@setOnClickListener
            }
            txtBanner.text = "กำลังสแกน BMS Mode 22 เชิงลึก (Read-Only)..."
            client.probeBmsMode22ReadOnly(
                dev.address,
                onProgress = { msg ->
                    (context as? android.app.Activity)?.runOnUiThread {
                        txtBanner.text = msg
                    }
                },
                onComplete = { hits ->
                    (context as? android.app.Activity)?.runOnUiThread {
                        val body = if (hits.isEmpty()) "ไม่พบ PID เพิ่มเติมในรอบนี้" else hits.joinToString("\n")
                        txtBanner.text = "สแกนเสร็จสิ้น (${hits.size} รายการ)"
                        val pad = (16 * context.resources.displayMetrics.density).toInt()
                        val box = android.widget.LinearLayout(context).apply {
                            orientation = android.widget.LinearLayout.VERTICAL
                            setBackgroundResource(R.drawable.bg_glass_dialog)
                            setPadding(pad, pad, pad, pad)
                        }
                        val titleTv = TextView(context).apply {
                            text = "ผลสแกน BMS เชิงลึก (${hits.size} รายการ)"
                            setTextColor(android.graphics.Color.parseColor("#E6EDF3"))
                            textSize = 16f
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                        }
                        val scroll = android.widget.ScrollView(context).apply {
                            layoutParams = android.widget.LinearLayout.LayoutParams(
                                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                                (260 * context.resources.displayMetrics.density).toInt()
                            ).apply { topMargin = (10 * context.resources.displayMetrics.density).toInt() }
                        }
                        val bodyTv = TextView(context).apply {
                            text = body
                            typeface = android.graphics.Typeface.MONOSPACE
                            setTextColor(android.graphics.Color.parseColor("#5AC8FA"))
                            textSize = 11f
                        }
                        scroll.addView(bodyTv)
                        val resDialog = AlertDialog.Builder(context).setView(box).create()
                        resDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
                        val closeBtn = Button(context).apply {
                            text = "ปิด"
                            setBackgroundResource(R.drawable.bg_tile_slate)
                            setTextColor(android.graphics.Color.parseColor("#E6EDF3"))
                            layoutParams = android.widget.LinearLayout.LayoutParams(
                                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                                (40 * context.resources.displayMetrics.density).toInt()
                            ).apply { topMargin = (10 * context.resources.displayMetrics.density).toInt() }
                            setOnClickListener { resDialog.dismiss() }
                        }
                        box.addView(titleTv)
                        box.addView(scroll)
                        box.addView(closeBtn)
                        resDialog.show()
                        client.release()
                    } ?: client.release()
                }
            )
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }
}
