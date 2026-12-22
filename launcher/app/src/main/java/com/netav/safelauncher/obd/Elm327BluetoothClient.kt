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

                CrashLogger.info(appContext, "ELM327 read OK: ${device.name} v12=$v12 latency=${latencyMs}ms")
                onResult(
                    Elm327Snapshot(
                        connected = true,
                        deviceName = device.name ?: device.address,
                        aux12vVoltage = v12,
                        bcuLatencyMs = latencyMs,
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
