package com.netav.safelauncher.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.SystemClock
import com.netav.safelauncher.util.CrashLogger
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors

data class Elm327Snapshot(
    val connected: Boolean,
    val deviceName: String = "",
    val aux12vVoltage: Double? = null,
    val bcuLatencyMs: Int? = null,
    val hvSocPercent: Int? = null,
    val estRangeKm: Double? = null,
    val packVoltageV: Double? = null,
    val ecuTempC: Int? = null,
    val ecuClock: String? = null,
    val ecuPartNumber: String? = null,
    val ecuSwVersion: String? = null,
    val adapterInfo: String = "",
    val statusMessage: String = ""
)

/**
 * Safe Read-Only ELM327 Bluetooth SPP client for Phase 2.
 * Uses background executor so the UI never blocks or flickers.
 */
class Elm327BluetoothClient(context: Context) {

    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var socket: BluetoothSocket? = null

        @SuppressLint("MissingPermission")
    fun listPairedDevices(): List<BluetoothDevice> {
        return try {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
            if (!adapter.isEnabled) return emptyList()
            adapter.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList()
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "Cannot list paired BT devices", e)
            emptyList()
        }
    }

    /**
     * Scans for nearby Classic BT OBD2/ELM327 adapters and auto-pairs with PIN "1234"
     * via ACTION_PAIRING_REQUEST + setPin() (bypasses broken OEM head unit PIN dialogs).
     */
    @SuppressLint("MissingPermission")
    fun scanAndPairObd2(
        pin: String = "1234",
        timeoutMs: Long = 20_000L,
        onStatus: (String) -> Unit,
        onPaired: (BluetoothDevice?) -> Unit
    ) {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            onStatus("Bluetooth ปิดอยู่")
            onPaired(null)
            return
        }
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var finished = false
        var targetDevice: BluetoothDevice? = null

        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: android.content.Intent?) {
                if (finished) return
                val action = intent?.action ?: return
                val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                when (action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val name = dev?.name ?: return
                        if (isLikelyObd2Name(name) && targetDevice == null) {
                            targetDevice = dev
                            adapter.cancelDiscovery()
                            onStatus("พบ $name (${dev.address}) — กำลังจับคู่ PIN $pin...")
                            if (dev.bondState == BluetoothDevice.BOND_BONDED) {
                                finish(dev, "จับคู่ $name อยู่แล้ว")
                            } else {
                                dev.createBond()
                            }
                        }
                    }
                    BluetoothDevice.ACTION_PAIRING_REQUEST -> {
                        if (dev != null && (targetDevice?.address == dev.address || isLikelyObd2Name(dev.name ?: ""))) {
                            try {
                                dev.setPin(pin.toByteArray(Charsets.UTF_8))
                                abortBroadcast()
                                onStatus("ส่ง PIN $pin อัตโนมัติแล้ว...")
                            } catch (e: Exception) {
                                CrashLogger.warn(appContext, "setPin failed", e)
                            }
                        }
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        if (dev != null && targetDevice?.address == dev.address) {
                            val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                            if (state == BluetoothDevice.BOND_BONDED) {
                                finish(dev, "จับคู่ ${dev.name ?: dev.address} สำเร็จ!")
                            } else if (state == BluetoothDevice.BOND_NONE) {
                                finish(null, "จับคู่ไม่สำเร็จ (ลองเช็ก PIN/ไฟเลี้ยง OBD2)")
                            }
                        }
                    }
                }
            }

            fun finish(dev: BluetoothDevice?, msg: String) {
                if (finished) return
                finished = true
                try {
                    adapter.cancelDiscovery()
                } catch (_: Exception) {
                }
                try {
                    appContext.unregisterReceiver(this)
                } catch (_: Exception) {
                }
                onStatus(msg)
                onPaired(dev)
            }
        }

        val filter = android.content.IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            priority = android.content.IntentFilter.SYSTEM_HIGH_PRIORITY
        }
        appContext.registerReceiver(receiver, filter)
        adapter.cancelDiscovery()
        adapter.startDiscovery()
        onStatus("กำลังสแกนหา OBD2 / ELM327 (PIN $pin)...")

        mainHandler.postDelayed({
            if (!finished) {
                finished = true
                try {
                    adapter.cancelDiscovery()
                } catch (_: Exception) {
                }
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (_: Exception) {
                }
                onStatus("ไม่พบ OBD2 ใน ${timeoutMs / 1000} วิ")
                onPaired(null)
            }
        }, timeoutMs)
    }

    private fun isLikelyObd2Name(name: String): Boolean {
        val u = name.uppercase()
        return u.contains("OBD") || u.contains("ELM") || u.contains("VGATE") ||
            u.contains("V-LINK") || u.contains("VLINK") || u.contains("ICAR") ||
            u.contains("KONNWEI") || u.contains("VEEPEAK")
    }

    @SuppressLint("MissingPermission")
    fun readSnapshotOnce(
        deviceAddress: String,
        onResult: (Elm327Snapshot) -> Unit
    ) {
        executor.execute {
            var localSocket: BluetoothSocket? = null
            try {
                val adapter = BluetoothAdapter.getDefaultAdapter()
                    ?: throw IllegalStateException("จอนี้ไม่มี Bluetooth adapter")
                if (!adapter.isEnabled) throw IllegalStateException("Bluetooth ปิดอยู่")

                val device = adapter.getRemoteDevice(deviceAddress)
                localSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                adapter.cancelDiscovery()
                localSocket.connect()
                socket = localSocket

                val input = localSocket.inputStream
                val output = localSocket.outputStream

                // Safe read-only initialization
                sendReadOnly(output, input, "AT E0", 600)
                sendReadOnly(output, input, "AT L0", 600)
                sendReadOnly(output, input, "AT S0", 600)
                val info = sendReadOnly(output, input, "AT I", 800)

                val t0 = SystemClock.elapsedRealtime()
                val rvRaw = sendReadOnly(output, input, "AT RV", 1200)
                val latencyMs = (SystemClock.elapsedRealtime() - t0).toInt().coerceAtLeast(1)
                val v12 = Elm327Parser.parseAtRvVoltage(rvRaw)

                // Read verified Neta V UDS Mode 22 telemetry on 7E4 -> 7EA (strictly read-only)
                var hvSoc: Int? = null
                var estRange: Double? = null
                var packV: Double? = null
                var ecuTemp: Int? = null
                var ecuClock: String? = null
                var partNo: String? = null
                var swVer: String? = null
                try {
                    sendReadOnly(output, input, "AT H1", 500)
                    sendReadOnly(output, input, "AT SP6", 600)
                    sendReadOnly(output, input, "AT ST 32", 400)
                    sendReadOnly(output, input, "AT SH 7E4", 400)
                    hvSoc = Elm327Parser.parseHvSocPercent(sendReadOnly(output, input, "22F015", 600))
                    estRange = Elm327Parser.parseRangeKm(sendReadOnly(output, input, "220114", 600))
                    packV = Elm327Parser.parseCandidatePackVoltage(sendReadOnly(output, input, "220113", 600))
                    ecuTemp = Elm327Parser.parseCandidateTempC(sendReadOnly(output, input, "220106", 600))
                    ecuClock = Elm327Parser.parseEcuClock(sendReadOnly(output, input, "22F020", 800))
                    partNo = Elm327Parser.parseUdsAscii(sendReadOnly(output, input, "22F187", 800))
                    swVer = Elm327Parser.parseUdsAscii(sendReadOnly(output, input, "22F180", 800))
                } catch (e: Exception) {
                    CrashLogger.warn(appContext, "ELM327 Mode 22 optional read skipped", e)
                }

                CrashLogger.info(
                    appContext,
                    "ELM327 read OK: ${device.name} v12=$v12 soc=$hvSoc% range=${estRange}km packV=$packV latency=${latencyMs}ms"
                )
                onResult(
                    Elm327Snapshot(
                        connected = true,
                        deviceName = device.name ?: device.address,
                        aux12vVoltage = v12,
                        bcuLatencyMs = latencyMs,
                        hvSocPercent = hvSoc,
                        estRangeKm = estRange,
                        packVoltageV = packV,
                        ecuTempC = ecuTemp,
                        ecuClock = ecuClock,
                        ecuPartNumber = partNo,
                        ecuSwVersion = swVer,
                        adapterInfo = info.lineSequence().firstOrNull()?.trim().orEmpty(),
                        statusMessage = "อ่านค่าสำเร็จ (Read-Only)"
                    )
                )
            } catch (e: Exception) {
                CrashLogger.warn(appContext, "ELM327 read failed", e)
                onResult(
                    Elm327Snapshot(
                        connected = false,
                        statusMessage = "เชื่อมต่อ ELM327 ไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}"
                    )
                )
            } finally {
                try {
                    localSocket?.close()
                } catch (_: Exception) {
                }
                socket = null
            }
        }
    }

    /**
     * Safe Read-Only UDS Mode 22 probe across common EV BMS/VCU CAN headers.
     * Strictly uses Elm327Parser.isReadOnlyCommand() — never writes/resets/clears ECUs.
     */
    @SuppressLint("MissingPermission")
    fun probeBmsMode22ReadOnly(
        deviceAddress: String,
        onProgress: (String) -> Unit,
        onComplete: (List<String>) -> Unit
    ) {
        executor.execute {
            val hits = mutableListOf<String>()
            var localSocket: BluetoothSocket? = null
            try {
                val adapter = BluetoothAdapter.getDefaultAdapter()
                    ?: throw IllegalStateException("จอนี้ไม่มี Bluetooth adapter")
                val device = adapter.getRemoteDevice(deviceAddress)
                localSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                adapter.cancelDiscovery()
                localSocket.connect()
                socket = localSocket
                val input = localSocket.inputStream
                val output = localSocket.outputStream

                sendReadOnly(output, input, "AT E0", 600)
                sendReadOnly(output, input, "AT L0", 600)
                sendReadOnly(output, input, "AT S0", 600)
                sendReadOnly(output, input, "AT H1", 600)
                sendReadOnly(output, input, "AT SP6", 800)

                // Phase 1: Test 29-bit 500kbps CAN (AT SP7) read-only
                onProgress("ทดสอบ 29-bit CAN (AT SP7)...")
                sendReadOnly(output, input, "AT ST 32", 500)
                sendReadOnly(output, input, "AT SP7", 800)
                for (did in listOf("0100", "22F190", "22F187", "22F015", "220101")) {
                    val raw = sendReadOnly(output, input, did, 600)
                        .replace("\r", " ")
                        .replace("\n", " ")
                        .replace(">", "")
                        .trim()
                    val upper = raw.uppercase()
                    if (raw.isEmpty() || upper.contains("NO DATA") || upper.contains("ERROR") || upper.contains("UNABLE")) continue
                    val displayRaw = if (did == "22F190") "<VIN_OK>" else raw
                    val line = "[SP7 $did] => $displayRaw"
                    hits.add(line)
                    CrashLogger.info(appContext, "BMS_SP7: $line")
                }

                // Restore 11-bit 500kbps CAN (AT SP6) and snapshot 7E4 live DIDs for diffing vs noon
                onProgress("กลับสู่ 11-bit (AT SP6) & เทียบค่า 7E4...")
                sendReadOnly(output, input, "AT SP6", 800)
                sendReadOnly(output, input, "AT ST 19", 500)
                sendReadOnly(output, input, "AT SH 7E4", 500)
                val diffDids = listOf(
                    "220105", "220106", "220107", "220108", "220109",
                    "220112", "220113", "220114", "220118", "220119",
                    "22F012", "22F013", "22F015"
                )
                for (did in diffDids) {
                    val raw = sendReadOnly(output, input, did, 450)
                        .replace("\r", " ")
                        .replace("\n", " ")
                        .replace(">", "")
                        .trim()
                    val upper = raw.uppercase()
                    if (raw.isEmpty() || upper.contains("NO DATA") || upper.contains("ERROR") || upper.contains("UNABLE")) continue
                    val line = "[7E4 $did] => $raw"
                    hits.add(line)
                    CrashLogger.info(appContext, "BMS_SP7: $line")
                }

                CrashLogger.info(appContext, "BMS_SP7 DONE: ${hits.size} hits")
                onComplete(hits)
            } catch (e: Exception) {
                CrashLogger.warn(appContext, "BMS_PROBE failed", e)
                hits.add("ERROR: ${e.message ?: e.javaClass.simpleName}")
                onComplete(hits)
            } finally {
                try {
                    localSocket?.close()
                } catch (_: Exception) {
                }
                socket = null
            }
        }
    }

    private fun sendReadOnly(
        output: OutputStream,
        input: InputStream,
        command: String,
        timeoutMs: Long
    ): String {
        require(Elm327Parser.isReadOnlyCommand(command)) {
            "Blocked non-read-only command: $command"
        }
        output.write("$command\r".toByteArray(Charsets.US_ASCII))
        output.flush()
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        val sb = StringBuilder()
        val buf = ByteArray(128)
        while (SystemClock.elapsedRealtime() < deadline) {
            if (input.available() > 0) {
                val n = input.read(buf)
                if (n > 0) {
                    val chunk = String(buf, 0, n, Charsets.US_ASCII)
                    sb.append(chunk)
                    if (chunk.contains('>')) break
                }
            } else {
                Thread.sleep(20)
            }
        }
        return sb.toString().trim()
    }

    fun release() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        executor.shutdownNow()
    }

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
