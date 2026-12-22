package com.netav.safelauncher.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.netav.safelauncher.data.HealthStatus

data class GpsSnapshot(
    val permissionGranted: Boolean = false,
    val gpsProviderPresent: Boolean = false,
    val gpsProviderEnabled: Boolean = false,
    val networkProviderPresent: Boolean = false,
    val networkProviderEnabled: Boolean = false,
    val passiveProviderPresent: Boolean = false,
    val satellitesVisible: Int = 0,
    val satellitesUsed: Int = 0,
    val avgCn0DbHz: Float = 0f,
    val lastLocation: Location? = null,
    val speedKmh: Float? = null,
    val lastFixAgeSeconds: Long? = null,
    val overallStatus: HealthStatus = HealthStatus.UNKNOWN,
    val verdictThai: String = "กำลังตรวจสอบ..."
)

class GpsSpeedHelper(context: Context) {

    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var listener: ((GpsSnapshot) -> Unit)? = null
    private var running = false
    private var lastLocation: Location? = null
    private var satellitesVisible = 0
    private var satellitesUsed = 0
    private var avgCn0DbHz = 0f

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastLocation = location
            emit()
        }

        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) = emit()
        override fun onProviderDisabled(provider: String) = emit()
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val count = status.satelliteCount
            var used = 0
            var cn0Sum = 0f
            var cn0Count = 0
            for (i in 0 until count) {
                if (status.usedInFix(i)) used++
                val cn0 = status.getCn0DbHz(i)
                if (cn0 > 0f) {
                    cn0Sum += cn0
                    cn0Count++
                }
            }
            satellitesVisible = count
            satellitesUsed = used
            avgCn0DbHz = if (cn0Count > 0) cn0Sum / cn0Count else 0f
            emit()
        }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun start(onUpdate: (GpsSnapshot) -> Unit) {
        listener = onUpdate
        if (running) {
            emit()
            return
        }
        val lm = locationManager
        if (lm == null || !hasLocationPermission()) {
            emit()
            return
        }
        running = true
        try {
            if (isProviderPresent(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    0f,
                    locationListener,
                    Looper.getMainLooper()
                )
                lastLocation = lastLocation ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            }
            if (isProviderPresent(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    3000L,
                    5f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
            lm.registerGnssStatusCallback(gnssCallback, mainHandler)
            CrashLogger.info(appContext, "GPS helper started")
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "GPS start failed", e)
        }
        emit()
    }

    fun stop() {
        if (!running) {
            listener = null
            return
        }
        running = false
        try {
            locationManager?.removeUpdates(locationListener)
            locationManager?.unregisterGnssStatusCallback(gnssCallback)
        } catch (_: Exception) {
        }
        listener = null
    }

    fun snapshot(): GpsSnapshot {
        val perm = hasLocationPermission()
        val gpsPresent = isProviderPresent(LocationManager.GPS_PROVIDER)
        val gpsEnabled = isProviderEnabled(LocationManager.GPS_PROVIDER)
        val netPresent = isProviderPresent(LocationManager.NETWORK_PROVIDER)
        val netEnabled = isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        val passivePresent = isProviderPresent(LocationManager.PASSIVE_PROVIDER)

        val loc = lastLocation
        val ageSec = loc?.let { ((System.currentTimeMillis() - it.time) / 1000L).coerceAtLeast(0L) }
        val isFreshGps = loc != null && loc.provider == LocationManager.GPS_PROVIDER && (ageSec ?: 999L) <= 30L
        val speedKmh = if (loc != null && loc.hasSpeed() && (ageSec ?: 999L) <= 15L) {
            (loc.speed * 3.6f).coerceAtLeast(0f)
        } else {
            null
        }

        val (status, verdict) = when {
            !perm -> HealthStatus.WATCH to "ยังไม่ได้อนุญาตสิทธิ์ Location"
            !gpsPresent -> HealthStatus.LOW to "จอนี้ไม่มี GPS_PROVIDER โดยตรง — แนะนำใช้ Android Auto/CarPlay"
            !gpsEnabled -> HealthStatus.WATCH to "ปิด GPS อยู่ในระบบ — กดเปิดในหน้า Location Settings"
            isFreshGps -> HealthStatus.NORMAL to "GPS ใช้งานได้จริง! ลงแอปแผนที่และแชร์เน็ตได้เลย"
            satellitesVisible > 0 -> HealthStatus.WATCH to "เจอชิป GPS ($satellitesVisible ดวง) กำลังรอจับพิกัดในที่โล่ง"
            else -> HealthStatus.LOW to "ยังไม่พบดาวเทียม — ลองจอดที่โล่งหรือเช็คว่า T-Box ส่ง GPS มาจอหรือไม่"
        }

        return GpsSnapshot(
            permissionGranted = perm,
            gpsProviderPresent = gpsPresent,
            gpsProviderEnabled = gpsEnabled,
            networkProviderPresent = netPresent,
            networkProviderEnabled = netEnabled,
            passiveProviderPresent = passivePresent,
            satellitesVisible = satellitesVisible,
            satellitesUsed = satellitesUsed,
            avgCn0DbHz = avgCn0DbHz,
            lastLocation = loc,
            speedKmh = speedKmh,
            lastFixAgeSeconds = ageSec,
            overallStatus = status,
            verdictThai = verdict
        )
    }

    private fun emit() {
        val cb = listener ?: return
        cb(snapshot())
    }

    private fun isProviderPresent(name: String): Boolean {
        return try {
            locationManager?.allProviders?.contains(name) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun isProviderEnabled(name: String): Boolean {
        return try {
            locationManager?.isProviderEnabled(name) == true
        } catch (_: Exception) {
            false
        }
    }
}
