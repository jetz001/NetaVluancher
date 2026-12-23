package com.netav.safelauncher.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import com.netav.safelauncher.MainActivity
import com.netav.safelauncher.R
import com.netav.safelauncher.data.SafeLauncherPrefs
import com.netav.safelauncher.util.CrashLogger
import kotlin.math.abs

/**
 * Opt-in floating translucent mic button (Default: OFF).
 * Draggable across the screen, remembers last position, tap to trigger voice command,
 * long-press to dismiss immediately. Degrades cleanly if overlay permission is revoked.
 */
class FloatingMicService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private lateinit var prefs: SafeLauncherPrefs

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = SafeLauncherPrefs(this)
        if (!Settings.canDrawOverlays(this)) {
            CrashLogger.warn(this, "FloatingMicService stopped: overlay permission not granted")
            stopSelf()
            return
        }
        startForegroundNotification()
        showBubble()
    }

    private fun startForegroundNotification() {
        val channelId = "netav_floating_mic"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "NetaV Floating Mic",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("NetaV ปุ่มไมค์ลอย")
            .setContentText("แตะปุ่มเพื่อพูดสั่งงาน • กดค้างเพื่อซ่อน")
            .setSmallIcon(R.drawable.ic_mic_lucide)
            .build()
        startForeground(NOTIF_ID, notification)
    }

    private fun showBubble() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val d = resources.displayMetrics.density
        val sizePx = (52 * d).toInt()
        val gapPx = (8 * d).toInt()

        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            alpha = IDLE_ALPHA
        }

        val homeBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_home)
            setColorFilter(Color.parseColor("#ECEAE4"))
            val pad = (13 * d).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC14181F"))
                setStroke((1 * d).toInt().coerceAtLeast(1), Color.parseColor("#8830D158"))
            }
            setOnClickListener {
                val i = Intent(this@FloatingMicService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(i)
            }
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic_lucide)
            setColorFilter(Color.parseColor("#ECEAE4"))
            val pad = (13 * d).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC14181F"))
                setStroke((1 * d).toInt().coerceAtLeast(1), Color.parseColor("#886EA8FF"))
            }
        }

        row.addView(homeBtn, android.widget.LinearLayout.LayoutParams(sizePx, sizePx).apply {
            marginEnd = gapPx
        })
        row.addView(icon, android.widget.LinearLayout.LayoutParams(sizePx, sizePx))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.floatingMicX
            y = prefs.floatingMicY
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var isDragging = false

        icon.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    isDragging = false
                    row.alpha = ACTIVE_ALPHA
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) {
                        isDragging = true
                        params.x = (startX + dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        try {
                            wm.updateViewLayout(row, params)
                        } catch (_: Exception) {
                        }
                    }
                    isDragging
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    row.alpha = IDLE_ALPHA
                    if (isDragging) {
                        prefs.floatingMicX = params.x
                        prefs.floatingMicY = params.y
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        icon.setOnClickListener {
            val openVoice = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_TRIGGER_VOICE, true)
            }
            try {
                startActivity(openVoice)
            } catch (e: Exception) {
                CrashLogger.warn(this, "Floating mic launch failed", e)
            }
        }

        icon.setOnLongClickListener {
            prefs.floatingMicEnabled = false
            Toast.makeText(this, "ปิดปุ่มลอยแล้ว (เปิดใหม่ได้ที่ SETTING)", Toast.LENGTH_SHORT).show()
            stopSelf()
            true
        }

        try {
            wm.addView(row, params)
            bubbleView = row
            layoutParams = params
            CrashLogger.info(this, "FloatingMicService started (opt-in Home+Mic pill)")
        } catch (e: Exception) {
            CrashLogger.warn(this, "Cannot add floating mic overlay", e)
            stopSelf()
        }
    }

    override fun onDestroy() {
        val view = bubbleView
        if (view != null) {
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
            bubbleView = null
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TRIGGER_VOICE = "extra_trigger_voice"
        private const val NOTIF_ID = 4102
        private const val IDLE_ALPHA = 0.42f
        private const val ACTIVE_ALPHA = 0.92f
    }
}
