package com.netav.safelauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight native Canvas waveform indicator for live voice feedback.
 * Shows ambient vs active speech amplitude cleanly without heavy GPU blur/shaders.
 */
class VoiceWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barCount = 18
    private val levels = FloatArray(barCount) { 0.08f }
    private var speechActive = false

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#6EA8FF")
    }
    private val rect = RectF()

    fun pushAmplitude(rawAmplitude: Int, isSpeech: Boolean) {
        speechActive = isSpeech
        val normalized = (rawAmplitude / 12000f).coerceIn(0.06f, 1.0f)
        for (i in 0 until barCount - 1) {
            levels[i] = levels[i + 1]
        }
        levels[barCount - 1] = normalized
        invalidate()
    }

    fun reset() {
        speechActive = false
        for (i in levels.indices) levels[i] = 0.08f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val slotW = w / barCount
        val barW = slotW * 0.56f
        val cy = h / 2f
        val maxHalfH = h * 0.44f

        barPaint.color = when {
            speechActive -> Color.parseColor("#34D399")
            else -> Color.parseColor("#6EA8FF")
        }

        for (i in 0 until barCount) {
            val halfH = (levels[i] * maxHalfH).coerceAtLeast(3f)
            val cx = slotW * i + slotW / 2f
            rect.set(cx - barW / 2f, cy - halfH, cx + barW / 2f, cy + halfH)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
        }
    }
}
