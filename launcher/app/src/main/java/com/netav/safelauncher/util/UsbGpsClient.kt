package com.netav.safelauncher.util

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.LocationProvider
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

data class UsbGpsUpdate(
    val connected: Boolean,
    val hasFix: Boolean,
    val deviceName: String = "",
    val location: Location? = null,
    val satellites: Int = 0,
    val statusText: String = "",
    val lastRawSentence: String = ""
)

/**
 * Pure Android UsbManager CDC-ACM reader for VK-162 (u-blox 7, VID 0x1546 / PID 0x01a7).
 * Zero external libraries. Strictly read-only NMEA stream -> NmeaParser.
 */
class UsbGpsClient(context: Context) {

    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var mockProviderRegistered = false
    private var mockAllowed = true

    private var callback: ((UsbGpsUpdate) -> Unit)? = null
    private var receiverRegistered = false
    private var connection: UsbDeviceConnection? = null
    private var claimedInterfaces: List<UsbInterface> = emptyList()
    private var readThread: Thread? = null

    private var lastLat: Double? = null
    private var lastLon: Double? = null
    private var lastSpeedKmh: Float? = null
    private var lastBearing: Float? = null
    private var prevBearingLoc: Location? = null
    private var lastSats: Int = 0
    private var lastHdop: Float? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            when (action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && device != null && isSupportedGps(device)) {
                        startReading(device)
                    } else if (!granted && device != null) {
                        postUpdate(
                            UsbGpsUpdate(
                                connected = true,
                                hasFix = false,
                                deviceName = device.productName ?: "VK-162",
                                statusText = "ไม่ได้รับสิทธิ์เปิด USB GPS"
                            )
                        )
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null && isSupportedGps(device)) {
                        ensureConnected(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null && isSupportedGps(device)) {
                        closeConnection()
                        postUpdate(
                            UsbGpsUpdate(
                                connected = false,
                                hasFix = false,
                                statusText = "ถอด USB GPS แล้ว"
                            )
                        )
                    }
                }
            }
        }
    }

    fun start(onUpdate: (UsbGpsUpdate) -> Unit) {
        callback = onUpdate
        val um = usbManager ?: return
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            appContext.registerReceiver(usbReceiver, filter)
            receiverRegistered = true
        }
        val found = um.deviceList.values.firstOrNull { isSupportedGps(it) }
        if (found != null) {
            ensureConnected(found)
        }
    }

    fun stop() {
        running.set(false)
        closeConnection()
        if (receiverRegistered) {
            try {
                appContext.unregisterReceiver(usbReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        callback = null
    }

    private fun isSupportedGps(device: UsbDevice): Boolean {
        if (device.vendorId == UBLOX_VID && (device.productId == UBLOX7_PID || device.productId == UBLOX8_PID)) {
            return true
        }
        return false
    }

    private fun ensureConnected(device: UsbDevice) {
        val um = usbManager ?: return
        if (running.get()) return
        val name = device.productName ?: "VK-162 (${device.vendorId}:${device.productId})"
        if (um.hasPermission(device)) {
            startReading(device)
        } else {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(appContext, 0, Intent(ACTION_USB_PERMISSION), flags)
            postUpdate(
                UsbGpsUpdate(
                    connected = true,
                    hasFix = false,
                    deviceName = name,
                    statusText = "พบ VK-162 — แตะอนุญาตใช้งาน USB"
                )
            )
            um.requestPermission(device, pi)
        }
    }

    private fun startReading(device: UsbDevice) {
        val um = usbManager ?: return
        if (running.get()) return

        var commIf: UsbInterface? = null
        var dataIf: UsbInterface? = null
        var inEp: UsbEndpoint? = null

        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            when (iface.interfaceClass) {
                UsbConstants.USB_CLASS_COMM -> if (commIf == null) commIf = iface
                UsbConstants.USB_CLASS_CDC_DATA -> {
                    for (e in 0 until iface.endpointCount) {
                        val ep = iface.getEndpoint(e)
                        if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_IN) {
                            dataIf = iface
                            inEp = ep
                            break
                        }
                    }
                }
            }
        }

        // Fallback: any interface with bulk IN endpoint
        if (inEp == null) {
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                for (e in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_IN) {
                        dataIf = iface
                        inEp = ep
                        break
                    }
                }
                if (inEp != null) break
            }
        }

        val targetIf = dataIf
        val targetEp = inEp
        val name = device.productName ?: "VK-162"
        if (targetIf == null || targetEp == null) {
            postUpdate(UsbGpsUpdate(true, false, name, statusText = "ไม่พบ endpoint USB GPS"))
            return
        }

        val conn = um.openDevice(device)
        if (conn == null) {
            postUpdate(UsbGpsUpdate(true, false, name, statusText = "เปิดพอร์ต USB GPS ไม่สำเร็จ"))
            return
        }

        val claimed = mutableListOf<UsbInterface>()
        if (commIf != null && conn.claimInterface(commIf, true)) {
            claimed.add(commIf)
        }
        if (conn.claimInterface(targetIf, true)) {
            claimed.add(targetIf)
        } else {
            conn.close()
            postUpdate(UsbGpsUpdate(true, false, name, statusText = "claimInterface USB GPS ไม่สำเร็จ"))
            return
        }

        // Standard CDC-ACM 9600 bps, 8N1 + DTR/RTS
        val commIndex = commIf?.id ?: 0
        val lineCoding = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(9600) // baud rate
            put(0.toByte()) // 1 stop bit
            put(0.toByte()) // no parity
            put(8.toByte()) // 8 data bits
        }.array()
        conn.controlTransfer(0x21, 0x20, 0, commIndex, lineCoding, lineCoding.size, 500)
        conn.controlTransfer(0x21, 0x22, 0x03, commIndex, null, 0, 500)

        connection = conn
        claimedInterfaces = claimed
        running.set(true)
        postUpdate(
            UsbGpsUpdate(
                connected = true,
                hasFix = false,
                deviceName = name,
                statusText = "ต่อ VK-162 แล้ว • รอจับดาวเทียม..."
            )
        )

        readThread = Thread({
            val buf = ByteArray(1024)
            val lineBuf = StringBuilder(256)
            while (running.get()) {
                val n = try {
                    conn.bulkTransfer(targetEp, buf, buf.size, 1000)
                } catch (_: Exception) {
                    -1
                }
                if (n > 0) {
                    for (i in 0 until n) {
                        val c = buf[i].toInt().toChar()
                        if (c == '\n' || c == '\r') {
                            if (lineBuf.isNotEmpty()) {
                                handleSentence(name, lineBuf.toString())
                                lineBuf.setLength(0)
                            }
                        } else if (lineBuf.length < 240) {
                            lineBuf.append(c)
                        }
                    }
                }
            }
        }, "UsbGpsReader").apply {
            isDaemon = true
            start()
        }
    }

    private fun handleSentence(deviceName: String, sentence: String) {
        val fix = NmeaParser.parseLine(sentence) ?: return
        fix.satellites?.let { lastSats = it }
        fix.hdop?.let { lastHdop = it }

        if (fix.valid && fix.latitude != null && fix.longitude != null) {
            lastLat = fix.latitude
            lastLon = fix.longitude
            if (fix.speedKmh != null) {
                lastSpeedKmh = fix.speedKmh
            }
            val loc = Location("usb_vk162").apply {
                latitude = fix.latitude
                longitude = fix.longitude
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                accuracy = ((lastHdop ?: 1.5f) * 5f).coerceIn(3f, 50f)
                lastSpeedKmh?.let { speed = it / 3.6f }
            }
            val prev = prevBearingLoc
            if (prev != null && prev.distanceTo(loc) >= 4f && (lastSpeedKmh ?: 0f) >= 2f) {
                lastBearing = prev.bearingTo(loc).let { if (it < 0f) it + 360f else it }
                prevBearingLoc = loc
            } else if (prev == null) {
                prevBearingLoc = loc
            }
            lastBearing?.let { loc.bearing = it }
            pushMockLocation(loc)
            postUpdate(
                UsbGpsUpdate(
                    connected = true,
                    hasFix = true,
                    deviceName = deviceName,
                    location = loc,
                    satellites = lastSats,
                    statusText = "VK-162 ล็อกแล้ว ($lastSats ดวง)${if (mockProviderRegistered) " · Bridge ON" else ""}",
                    lastRawSentence = sentence
                )
            )
        } else if (sentence.contains("GGA", ignoreCase = true)) {
            postUpdate(
                UsbGpsUpdate(
                    connected = true,
                    hasFix = false,
                    deviceName = deviceName,
                    satellites = lastSats,
                    statusText = "VK-162 หาดาวเทียม ($lastSats ดวง)...",
                    lastRawSentence = sentence
                )
            )
        }
    }

    private fun ensureMockProvider(): Boolean {
        if (!mockAllowed) return false
        if (mockProviderRegistered) return true
        val lm = locationManager ?: return false
        return try {
            try {
                lm.removeTestProvider(LocationManager.GPS_PROVIDER)
            } catch (_: Exception) {
            }
            @Suppress("DEPRECATION")
            lm.addTestProvider(
                LocationManager.GPS_PROVIDER,
                false, // requiresNetwork
                false, // requiresSatellite
                false, // requiresCell
                false, // hasMonetaryCost
                true,  // supportsAltitude
                true,  // supportsSpeed
                true,  // supportsBearing
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE
            )
            lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
            lm.setTestProviderStatus(
                LocationManager.GPS_PROVIDER,
                LocationProvider.AVAILABLE,
                null,
                System.currentTimeMillis()
            )
            mockProviderRegistered = true
            true
        } catch (_: SecurityException) {
            mockAllowed = false
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun pushMockLocation(source: Location) {
        if (!ensureMockProvider()) return
        val lm = locationManager ?: return
        try {
            val mock = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = source.latitude
                longitude = source.longitude
                accuracy = source.accuracy
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                if (source.hasSpeed()) speed = source.speed
                if (source.hasBearing()) bearing = source.bearing
                altitude = 0.0
            }
            lm.setTestProviderLocation(LocationManager.GPS_PROVIDER, mock)
        } catch (_: SecurityException) {
            mockAllowed = false
            mockProviderRegistered = false
        } catch (_: Exception) {
        }
    }

    private fun removeMockProvider() {
        if (!mockProviderRegistered) return
        try {
            locationManager?.removeTestProvider(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) {
        }
        mockProviderRegistered = false
    }

    private fun closeConnection() {
        running.set(false)
        removeMockProvider()
        val conn = connection
        connection = null
        claimedInterfaces.forEach {
            try {
                conn?.releaseInterface(it)
            } catch (_: Exception) {
            }
        }
        claimedInterfaces = emptyList()
        try {
            conn?.close()
        } catch (_: Exception) {
        }
        readThread = null
    }

    private fun postUpdate(update: UsbGpsUpdate) {
        mainHandler.post { callback?.invoke(update) }
    }

    companion object {
        const val UBLOX_VID = 0x1546 // 5446
        const val UBLOX7_PID = 0x01a7 // 423 (VK-162)
        const val UBLOX8_PID = 0x01a8 // 424
        private const val ACTION_USB_PERMISSION = "com.netav.safelauncher.USB_GPS_PERMISSION"
    }
}
