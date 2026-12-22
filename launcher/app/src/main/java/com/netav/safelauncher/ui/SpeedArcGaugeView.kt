package com.netav.safelauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.netav.safelauncher.data.HealthStatus
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Kestrel-65 inspired precision instrument speedometer gauge.
 * Flat anodized ticks + restrained Bone/Emerald arc — zero heavy shaders, zero flicker.
 */
class SpeedArcGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var speedKmh: Float? = null
    private var maxSpeedKmh: Float = 140f
    private var gpsStatus: HealthStatus = HealthStatus.UNKNOWN

    private val arcRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        color = Color.parseColor("#2A2F3A")
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        color = Color.parseColor("#ECEAE4")
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#475060")
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#ECEAE4")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9BA1AC")
        textAlign = Paint.Align.CENTER
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9BA1AC")
        textAlign = Paint.Align.CENTER
    }

    fun update(speedKmh: Float?, status: HealthStatus) {
        this.speedKmh = speedKmh
        this.gpsStatus = status
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val stroke = min(w, h) * 0.065f
        trackPaint.strokeWidth = stroke
        progressPaint.strokeWidth = stroke
        val pad = stroke * 1.1f
        val size = min(w, h) - pad * 2f
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        arcRect.set(left, top, left + size, top + size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val size = min(width, height).toFloat()
        val outerR = arcRect.width() / 2f + trackPaint.strokeWidth * 0.65f
        val innerR = arcRect.width() / 2f + trackPaint.strokeWidth * 0.15f

        // Precision radial drafting ticks (every 20 km/h across 240 deg)
        val tickCount = 12
        for (i in 0..tickCount) {
            val angleDeg = 150.0 + (240.0 * i / tickCount)
            val rad = Math.toRadians(angleDeg)
            val sx = cx + (cos(rad) * innerR).toFloat()
            val sy = cy + (sin(rad) * innerR).toFloat()
            val ex = cx + (cos(rad) * outerR).toFloat()
            val ey = cy + (sin(rad) * outerR).toFloat()
            tickPaint.color = if (i % 2 == 0) Color.parseColor("#666C78") else Color.parseColor("#303642")
            canvas.drawLine(sx, sy, ex, ey, tickPaint)
        }

        // Main precision arc
        canvas.drawArc(arcRect, 150f, 240f, false, trackPaint)

        val currentSpeed = speedKmh
        if (currentSpeed != null) {
            val fraction = (currentSpeed / maxSpeedKmh).coerceIn(0f, 1f)
            progressPaint.color = when {
                currentSpeed >= 110f -> Color.parseColor("#E5A93C")
                currentSpeed >= 1f -> Color.parseColor("#34D399")
                else -> Color.parseColor("#ECEAE4")
            }
            canvas.drawArc(arcRect, 150f, 240f * fraction, false, progressPaint)
        }

        // Value text (tabular bold Bone off-white)
        valuePaint.textSize = size * 0.30f
        val displayValue = if (currentSpeed != null) currentSpeed.toInt().toString() else "--"
        canvas.drawText(displayValue, cx, cy + valuePaint.textSize * 0.22f, valuePaint)

        // Unit label
        unitPaint.textSize = size * 0.095f
        canvas.drawText("KM/H", cx, cy + valuePaint.textSize * 0.64f, unitPaint)

        // Restrained status indicator dot
        dotPaint.color = when (gpsStatus) {
            HealthStatus.NORMAL -> Color.parseColor("#34D399")
            HealthStatus.WATCH -> Color.parseColor("#E5A93C")
            HealthStatus.LOW -> Color.parseColor("#E05D5D")
            HealthStatus.UNKNOWN -> Color.parseColor("#666C78")
        }
        val dotY = cy + size * 0.33f
        canvas.drawCircle(cx - size * 0.14f, dotY, size * 0.04f, dotPaint)

        dotLabelPaint.textSize = size * 0.088f
        canvas.drawText("GPS", cx + size * 0.05f, dotY + dotLabelPaint.textSize * 0.34f, dotLabelPaint)
    }
}
