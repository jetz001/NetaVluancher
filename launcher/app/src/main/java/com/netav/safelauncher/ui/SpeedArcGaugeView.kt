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
 * Exact Kestrel-65 instrument-grade radial gauge:
 * hairline #191C20 track, #6EA8FF active curve, #FF6A3D hot marker, #F4F3F0 tabular numerals.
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
    private val backingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#CC070809")
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#2A2F37")
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        color = Color.parseColor("#191C20")
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        color = Color.parseColor("#6EA8FF")
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#4E535A")
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F3F0")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8F9299")
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.16f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8F9299")
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.12f
    }

    fun update(speedKmh: Float?, status: HealthStatus) {
        this.speedKmh = speedKmh
        this.gpsStatus = status
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val stroke = min(w, h) * 0.055f
        trackPaint.strokeWidth = stroke
        progressPaint.strokeWidth = stroke
        val pad = stroke * 1.3f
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
        val backingR = min(width, height) / 2f - 2f
        canvas.drawCircle(cx, cy, backingR, backingPaint)
        canvas.drawCircle(cx, cy, backingR, rimPaint)
        val outerR = arcRect.width() / 2f + trackPaint.strokeWidth * 1.15f
        val innerR = arcRect.width() / 2f + trackPaint.strokeWidth * 0.45f

        val tickCount = 14
        for (i in 0..tickCount) {
            val angleDeg = 150.0 + (240.0 * i / tickCount)
            val rad = Math.toRadians(angleDeg)
            val sx = cx + (cos(rad) * innerR).toFloat()
            val sy = cy + (sin(rad) * innerR).toFloat()
            val ex = cx + (cos(rad) * outerR).toFloat()
            val ey = cy + (sin(rad) * outerR).toFloat()
            tickPaint.color = when {
                i >= 11 -> Color.parseColor("#FF6A3D")
                i % 2 == 0 -> Color.parseColor("#4E535A")
                else -> Color.parseColor("#242930")
            }
            canvas.drawLine(sx, sy, ex, ey, tickPaint)
        }

        canvas.drawArc(arcRect, 150f, 240f, false, trackPaint)

        val currentSpeed = speedKmh
        if (currentSpeed != null) {
            val fraction = (currentSpeed / maxSpeedKmh).coerceIn(0f, 1f)
            progressPaint.color = when {
                currentSpeed >= 110f -> Color.parseColor("#FF6A3D")
                else -> Color.parseColor("#6EA8FF")
            }
            canvas.drawArc(arcRect, 150f, 240f * fraction, false, progressPaint)
        }

        valuePaint.textSize = size * 0.30f
        val displayValue = if (currentSpeed != null) currentSpeed.toInt().toString() else "--"
        canvas.drawText(displayValue, cx, cy + valuePaint.textSize * 0.22f, valuePaint)

        unitPaint.textSize = size * 0.088f
        canvas.drawText("KM/H", cx, cy + valuePaint.textSize * 0.62f, unitPaint)

        dotPaint.color = when (gpsStatus) {
            HealthStatus.NORMAL -> Color.parseColor("#34D399")
            HealthStatus.WATCH -> Color.parseColor("#FF6A3D")
            HealthStatus.LOW -> Color.parseColor("#E05D5D")
            HealthStatus.UNKNOWN -> Color.parseColor("#4E535A")
        }
        val dotY = cy + size * 0.34f
        canvas.drawRect(cx - size * 0.17f, dotY - size * 0.025f, cx - size * 0.12f, dotY + size * 0.025f, dotPaint)

        dotLabelPaint.textSize = size * 0.084f
        canvas.drawText("GPS", cx + size * 0.05f, dotY + dotLabelPaint.textSize * 0.34f, dotLabelPaint)
    }
}
