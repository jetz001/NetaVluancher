package com.netav.safelauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import com.netav.safelauncher.data.HealthStatus
import kotlin.math.min

/**
 * Lightweight native Canvas radial arc speedometer for EV Cockpit header.
 * Zero heavy shaders/animations to keep Neta V's GPU smooth and flicker-free.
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
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#243047")
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#22D3EE")
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1F5F9")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
    }

    fun update(speedKmh: Float?, status: HealthStatus) {
        this.speedKmh = speedKmh
        this.gpsStatus = status
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val stroke = min(w, h) * 0.085f
        trackPaint.strokeWidth = stroke
        progressPaint.strokeWidth = stroke
        val pad = stroke * 0.85f
        val size = min(w, h) - pad * 2f
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        arcRect.set(left, top, left + size, top + size)
        progressPaint.shader = SweepGradient(
            w / 2f,
            h / 2f,
            intArrayOf(
                Color.parseColor("#10B981"),
                Color.parseColor("#22D3EE"),
                Color.parseColor("#F59E0B"),
                Color.parseColor("#10B981")
            ),
            null
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val size = min(width, height).toFloat()

        // 240-degree gauge arc starting at 150 degrees
        canvas.drawArc(arcRect, 150f, 240f, false, trackPaint)

        val currentSpeed = speedKmh
        if (currentSpeed != null) {
            val fraction = (currentSpeed / maxSpeedKmh).coerceIn(0f, 1f)
            canvas.drawArc(arcRect, 150f, 240f * fraction, false, progressPaint)
        }

        // Value text
        valuePaint.textSize = size * 0.30f
        val displayValue = if (currentSpeed != null) currentSpeed.toInt().toString() else "--"
        canvas.drawText(displayValue, cx, cy + valuePaint.textSize * 0.22f, valuePaint)

        // Unit label
        unitPaint.textSize = size * 0.11f
        canvas.drawText("km/h", cx, cy + valuePaint.textSize * 0.68f, unitPaint)

        // GPS Status dot at bottom gap
        dotPaint.color = when (gpsStatus) {
            HealthStatus.NORMAL -> Color.parseColor("#10B981")
            HealthStatus.WATCH -> Color.parseColor("#F59E0B")
            HealthStatus.LOW -> Color.parseColor("#EF4444")
            HealthStatus.UNKNOWN -> Color.parseColor("#64748B")
        }
        val dotY = cy + size * 0.34f
        canvas.drawCircle(cx - size * 0.14f, dotY, size * 0.045f, dotPaint)

        dotLabelPaint.textSize = size * 0.095f
        canvas.drawText("GPS", cx + size * 0.05f, dotY + dotLabelPaint.textSize * 0.33f, dotLabelPaint)
    }
}
