package com.netav.safelauncher.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import com.netav.safelauncher.util.CrashLogger

class AppRepository(private val context: Context) {

    private val appContext = context.applicationContext
    private val pm = appContext.packageManager
    private val iconCache = LruCache<String, Drawable>(120)

    fun loadLaunchableApps(): List<AppInfo> {
        return try {
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(intent, 0) ?: emptyList()
            val myPackage = appContext.packageName
            resolved
                .filter { it.activityInfo?.packageName != null && it.activityInfo.packageName != myPackage }
                .distinctBy { it.activityInfo.packageName }
                .mapNotNull { ri ->
                    try {
                        val pkg = ri.activityInfo.packageName
                        val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                        val icon = getCachedResizedIcon(pkg) { ri.loadIcon(pm) }
                        AppInfo(
                            packageName = pkg,
                            label = label,
                            activityName = ri.activityInfo.name ?: "",
                            icon = icon
                        )
                    } catch (e: Exception) {
                        CrashLogger.warn(appContext, "Skip unreadable app entry", e)
                        null
                    }
                }
                .sortedBy { it.label.lowercase() }
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "loadLaunchableApps failed", e)
            emptyList()
        }
    }

    fun getAppLabel(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        return try {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info)?.toString()?.trim()?.ifEmpty { packageName }
        } catch (_: Exception) {
            null
        }
    }

    fun isPackageInstalled(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return try {
            pm.getLaunchIntentForPackage(packageName) != null
        } catch (_: Exception) {
            false
        }
    }

    fun findFirstInstalled(candidates: List<String>, allInstalled: List<AppInfo>? = null): String? {
        for (pkg in candidates) {
            if (isPackageInstalled(pkg)) return pkg
        }
        if (allInstalled != null) {
            for (hint in candidates) {
                val matched = allInstalled.firstOrNull {
                    it.packageName.contains(hint, ignoreCase = true)
                }
                if (matched != null) return matched.packageName
            }
        }
        return null
    }

    fun detectMapsPackage(bound: String?, allApps: List<AppInfo>): String? =
        takeIfInstalled(bound) ?: findFirstInstalled(MAPS_CANDIDATES, allApps)

    fun detectAaPackage(bound: String?, allApps: List<AppInfo>): String? =
        takeIfInstalled(bound) ?: findFirstInstalled(AA_CANDIDATES, allApps)

    fun detectCarPlayPackage(bound: String?, allApps: List<AppInfo>): String? =
        takeIfInstalled(bound) ?: findFirstInstalled(CARPLAY_CANDIDATES, allApps)

    fun detectCarScannerPackage(bound: String?, allApps: List<AppInfo>): String? =
        takeIfInstalled(bound) ?: findFirstInstalled(CAR_SCANNER_CANDIDATES, allApps)

    fun detectCarSettingsPackage(bound: String?, allApps: List<AppInfo>): String? =
        takeIfInstalled(bound) ?: findFirstInstalled(CAR_SETTINGS_CANDIDATES, allApps)

    fun detectChargerPackage(allApps: List<AppInfo>): String? =
        findFirstInstalled(CHARGER_CANDIDATES, allApps)

    fun detectLinePackage(allApps: List<AppInfo>): String? =
        findFirstInstalled(LINE_CANDIDATES, allApps)

    fun detectBrowserPackage(allApps: List<AppInfo>): String? =
        findFirstInstalled(BROWSER_CANDIDATES, allApps)

    fun safeOpenBrowser(hostContext: Context, url: String = "https://www.google.com", allApps: List<AppInfo> = emptyList()) {
        val pkg = detectBrowserPackage(allApps)
        if (pkg != null) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                hostContext.startActivity(intent)
                CrashLogger.info(appContext, "Opened browser $pkg -> $url")
                return
            } catch (_: Exception) {
            }
        }
        safeOpenUrl(hostContext, url)
    }

    fun safeOpenWazeNavigation(hostContext: Context, query: String) {
        val encoded = android.net.Uri.encode(query.trim())
        val deepLink = "waze://?q=$encoded&navigate=yes"
        val webFallback = "https://waze.com/ul?q=$encoded&navigate=yes"
        try {
            hostContext.startActivity(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(deepLink)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            CrashLogger.info(appContext, "Opened Waze deep link: $query")
        } catch (_: Exception) {
            safeOpenUrl(hostContext, webFallback)
        }
    }

    private fun takeIfInstalled(pkg: String?): String? =
        if (isPackageInstalled(pkg)) pkg else null

    /** Open Maps zoomed straight onto current VK-162 / GPS fix (e.g., Organic Maps z=16) with safe fallback. */
    fun safeOpenMapsAtLocation(
        hostContext: Context,
        packageName: String?,
        lat: Double?,
        lon: Double?,
        zoom: Int = 16,
        fallbackMessage: String
    ): Boolean {
        if (packageName.isNullOrBlank()) {
            Toast.makeText(hostContext, fallbackMessage, Toast.LENGTH_LONG).show()
            return false
        }
        if (lat != null && lon != null && (packageName.startsWith("app.organicmaps") || packageName.startsWith("net.osmand") || packageName == "com.google.android.apps.maps")) {
            try {
                val uri = Uri.parse(
                    String.format(java.util.Locale.US, "geo:%.6f,%.6f?z=%d", lat, lon, zoom.coerceIn(10, 19))
                )
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                hostContext.startActivity(intent)
                return true
            } catch (e: Exception) {
                CrashLogger.warn(hostContext, "geo: zoom launch failed for $packageName", e)
            }
        }
        return safeLaunchPackage(hostContext, packageName, fallbackMessage)
    }

    fun safeLaunchPackage(hostContext: Context, packageName: String?, fallbackMessage: String): Boolean {
        if (packageName.isNullOrBlank()) {
            Toast.makeText(hostContext, fallbackMessage, Toast.LENGTH_LONG).show()
            return false
        }
        return try {
            val launchIntent = pm.getLaunchIntentForPackage(packageName)
            if (launchIntent == null) {
                CrashLogger.warn(appContext, "No launch intent for $packageName")
                Toast.makeText(hostContext, fallbackMessage, Toast.LENGTH_LONG).show()
                false
            } else {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                hostContext.startActivity(launchIntent)
                CrashLogger.info(appContext, "Launched $packageName")
                true
            }
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "Failed to launch $packageName", e)
            Toast.makeText(hostContext, "เปิดแอปไม่ได้: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun safeOpenSettings(hostContext: Context, action: String) {
        try {
            val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            hostContext.startActivity(intent)
            CrashLogger.info(appContext, "Opened settings: $action")
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "Cannot open settings $action", e)
            try {
                hostContext.startActivity(
                    Intent(Settings.ACTION_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            } catch (e2: Exception) {
                CrashLogger.warn(appContext, "Cannot open fallback ACTION_SETTINGS", e2)
                Toast.makeText(hostContext, "เปิดหน้าตั้งค่าไม่ได้ใน ROM นี้", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun safeOpenStockHome(hostContext: Context) {
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            hostContext.startActivity(homeIntent)
            CrashLogger.info(appContext, "Switched to stock HOME")
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "Cannot switch to stock HOME", e)
            Toast.makeText(hostContext, "กลับหน้าโรงงานไม่ได้", Toast.LENGTH_SHORT).show()
        }
    }

    fun safeOpenUrl(hostContext: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            hostContext.startActivity(intent)
            CrashLogger.info(appContext, "Opened URL: $url")
        } catch (e: Exception) {
            CrashLogger.warn(appContext, "Cannot open URL $url", e)
            Toast.makeText(hostContext, "ไม่พบแอปเบราว์เซอร์/YouTube ในเครื่อง", Toast.LENGTH_SHORT).show()
        }
    }

    fun isNetworkConnected(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun getCachedResizedIcon(packageName: String, loader: () -> Drawable?): Drawable? {
        iconCache.get(packageName)?.let { return it }
        val raw = try {
            loader()
        } catch (_: Exception) {
            null
        } ?: return null
        val resized = resizeDrawable(raw, ICON_SIZE_PX)
        iconCache.put(packageName, resized)
        return resized
    }

    private fun resizeDrawable(drawable: Drawable, sizePx: Int): Drawable {
        return try {
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            BitmapDrawable(appContext.resources, bitmap)
        } catch (_: Exception) {
            drawable
        }
    }

    companion object {
        private const val ICON_SIZE_PX = 96

        val MAPS_CANDIDATES = listOf(
            "com.waze",
            "app.organicmaps.web",
            "app.organicmaps",
            "com.google.android.apps.maps",
            "com.huawei.maps.app",
            "net.osmand.plus",
            "net.osmand",
            "com.sygic.aura"
        )

        val AA_CANDIDATES = listOf(
            "gb.xxy.hr",
            "de.knieriem.openheadunit",
            "openheadunit",
            "com.google.android.projection.gearhead"
        )

        val CARPLAY_CANDIDATES = listOf(
            "cn.manstep.phonemirrorBox",
            "com.zjinnova.zlink",
            "zlink",
            "carlink",
            "tlink"
        )

        val CAR_SCANNER_CANDIDATES = listOf(
            "com.ovz.carscanner",
            "org.prowl.torque",
            "carscanner"
        )

        val CAR_SETTINGS_CANDIDATES = listOf(
            "com.hozon.settings",
            "com.hozon.vehicle",
            "com.neta.settings",
            "com.android.settings"
        )

        val CHARGER_CANDIDATES = listOf(
            "com.pugev.app",
            "com.pugev",
            "pugev",
            "com.plugshare.android",
            "plugshare"
        )

        val BROWSER_CANDIDATES = listOf(
            "com.brave.browser",
            "com.kiwibrowser.browser",
            "org.mozilla.firefox",
            "com.android.chrome"
        )

        val LINE_CANDIDATES = listOf(
            "jp.naver.line.android",
            "com.linecorp.linelite"
        )
    }
}
