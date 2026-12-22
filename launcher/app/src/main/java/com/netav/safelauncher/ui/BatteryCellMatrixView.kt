package com.netav.safelauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.netav.safelauncher.data.HealthStatus
import com.netav.safelauncher.util.BatteryHealthEvaluator
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Interactive 112-cell (1P112S LFP) visual matrix for Neta V HV battery pack.
 * Colors each cell Green / Yellow / Red relative to pack average & LFP safety limits.
 * Tap any cell to inspect Cell #, Voltage (V), and +/- mV deviation.
 */
class BatteryCellMatrixView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var cells: List<Double> = emptyList()
    private var packAvgV: Double = 0.0
    private var selectedIndex: Int = -1
    private val columns = 8
    private var onCellSelected: ((index: Int, voltage: Double, diffMv: Double, status: HealthStatus) -> Unit)? = null

    private val rect = RectF()
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#F8FAFC")
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B0F17")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
    }

    private var cellW = 0f
    private var cellH = 0f
    private var gapPx = 6f
    private var rows = 14

    fun setCells(voltages: List<Double>, onSelected: ((Int, Double, Double, HealthStatus) -> Unit)? = null) {
        cells = voltages
        packAvgV = if (voltages.isNotEmpty()) voltages.average() else 0.0
        selectedIndex = -1
        onCellSelected = onSelected
        rows = if (voltages.isNotEmpty()) ceil(voltages.size / columns.toDouble()).toInt() else 14
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val density = resources.displayMetrics.density
        val rowHeight = (28f * density).toInt()
        val desiredH = (rows * rowHeight + (rows + 1) * gapPx).toInt().coerceAtLeast((180 * density).toInt())
        setMeasuredDimension(w, desiredH)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cells.isEmpty()) {
            emptyPaint.textSize = 14f * resources.displayMetrics.scaledDensity
            canvas.drawText("ยังไม่มีข้อมูลเซลล์จริง — กดดูตัวอย่าง 112 เซลล์ หรือวาง CSV", width / 2f, height / 2f, emptyPaint)
            return
        }

        val totalGapX = gapPx * (columns + 1)
        val totalGapY = gapPx * (rows + 1)
        cellW = (width - totalGapX) / columns
        cellH = (height - totalGapY) / rows
        val radius = 6f
        labelPaint.textSize = (cellH * 0.42f).coerceIn(14f, 26f)

        cells.forEachIndexed { idx, v ->
            val r = idx / columns
            val c = idx % columns
            val left = gapPx + c * (cellW + gapPx)
            val top = gapPx + r * (cellH + gapPx)
            rect.set(left, top, left + cellW, top + cellH)

            val status = BatteryHealthEvaluator.evaluateCell(v, packAvgV)
            cellPaint.color = when (status) {
                HealthStatus.NORMAL -> Color.parseColor("#10B981")
                HealthStatus.WATCH -> Color.parseColor("#F59E0B")
                HealthStatus.LOW -> Color.parseColor("#EF4444")
                HealthStatus.UNKNOWN -> Color.parseColor("#475569")
            }
            canvas.drawRoundRect(rect, radius, radius, cellPaint)

            if (idx == selectedIndex) {
                canvas.drawRoundRect(rect, radius, radius, strokePaint)
            }

            val textY = rect.centerY() + labelPaint.textSize * 0.34f
            canvas.drawText("${idx + 1}", rect.centerX(), textY, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cells.isEmpty() || cellW <= 0f || cellH <= 0f) return false
        if (event.action == MotionEvent.ACTION_UP) {
            val c = floor((event.x - gapPx) / (cellW + gapPx)).toInt()
            val r = floor((event.y - gapPx) / (cellH + gapPx)).toInt()
            if (c in 0 until columns && r in 0 until rows) {
                val idx = r * columns + c
                if (idx in cells.indices) {
                    selectedIndex = idx
                    val v = cells[idx]
                    val diffMv = (v - packAvgV) * 1000.0
                    val status = BatteryHealthEvaluator.evaluateCell(v, packAvgV)
                    onCellSelected?.invoke(idx + 1, v, diffMv, status)
                    performClick()
                    invalidate()
                    return true
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
