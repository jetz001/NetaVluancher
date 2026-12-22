package com.netav.safelauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.netav.safelauncher.data.TripEfficiencyRecord
import java.util.Locale

/**
 * Lightweight bar trend chart showing recent trip efficiency (km/kWh) or cost (THB/km).
 */
class EfficiencyTrendView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var values: List<Double> = emptyList()
    private var showCostPerKm: Boolean = false

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    fun setRecords(records: List<TripEfficiencyRecord>, showCost: Boolean) {
        val recent = records.take(8).reversed()
        values = if (showCost) recent.map { it.bahtPerKm } else recent.map { it.kmPerKwh }
        showCostPerKm = showCost
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        if (values.isEmpty()) {
            emptyPaint.textSize = 12f * resources.displayMetrics.scaledDensity
            canvas.drawText("บันทึกทริปแรกเพื่อดูกราฟแนวโน้ม", width / 2f, height / 2f, emptyPaint)
            return
        }

        val padX = 8f * density
        val topPad = 20f * density
        val bottomPad = 10f * density
        val availW = (width - padX * 2f).coerceAtLeast(10f)
        val availH = (height - topPad - bottomPad).coerceAtLeast(10f)
        val maxVal = (values.maxOrNull() ?: 1.0).coerceAtLeast(0.1)
        val count = values.size
        val slotW = availW / count
        val barW = slotW * 0.62f

        labelPaint.textSize = 10f * resources.displayMetrics.scaledDensity

        values.forEachIndexed { idx, v ->
            val cx = padX + slotW * idx + slotW / 2f
            val left = cx - barW / 2f
            val right = cx + barW / 2f

            rect.set(left, topPad, right, topPad + availH)
            canvas.drawRoundRect(rect, 6f, 6f, bgPaint)

            val h = (v / maxVal * availH).toFloat().coerceIn(4f, availH)
            rect.set(left, topPad + availH - h, right, topPad + availH)
            barPaint.color = if (showCostPerKm) {
                Color.parseColor("#F59E0B")
            } else {
                Color.parseColor("#22D3EE")
            }
            canvas.drawRoundRect(rect, 6f, 6f, barPaint)

            val formatted = String.format(Locale.US, "%.1f", v)
            canvas.drawText(formatted, cx, topPad - 5f * density, labelPaint)
        }
    }
}
