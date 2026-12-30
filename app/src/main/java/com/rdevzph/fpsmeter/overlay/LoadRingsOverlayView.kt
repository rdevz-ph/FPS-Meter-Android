/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.roundToInt

/**
 * Separate floating circular progress gauge view for CPU and/or GPU load (%).
 * Used alongside the Chart overlay style so users can drag CPU/GPU circular gauges
 * independently anywhere on screen.
 */
class LoadRingsOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private var showCpu: Boolean = true
    private var showGpu: Boolean = true
    private var showCpuLabel: Boolean = true
    private var showGpuLabel: Boolean = true
    private var cpuLoadPercent: Float = -1f
    private var gpuLoadPercent: Float = -1f
    private var scaleFactor: Float = 1.0f
    private var contentAlpha: Float = 1.0f

    private val arcRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    fun updateData(
        showCpu: Boolean,
        showGpu: Boolean,
        showCpuLabel: Boolean,
        showGpuLabel: Boolean,
        cpuLoad: Float,
        gpuLoad: Float,
        textSizeSp: Float,
        alpha: Float
    ) {
        val newScale = (textSizeSp / 14f).coerceIn(0.75f, 1.55f)
        val layoutChanged = this.showCpu != showCpu ||
            this.showGpu != showGpu ||
            this.showCpuLabel != showCpuLabel ||
            this.showGpuLabel != showGpuLabel ||
            this.scaleFactor != newScale

        this.showCpu = showCpu
        this.showGpu = showGpu
        this.showCpuLabel = showCpuLabel
        this.showGpuLabel = showGpuLabel
        this.cpuLoadPercent = cpuLoad
        this.gpuLoadPercent = gpuLoad
        this.scaleFactor = newScale
        this.contentAlpha = alpha.coerceIn(0.2f, 1.0f)

        if (layoutChanged) {
            requestLayout()
        }
        invalidate()
    }

    private fun ringDiameterPx(): Float = 44f * density * scaleFactor
    private fun ringStrokePx(): Float = 4.2f * density * scaleFactor.coerceIn(0.85f, 1.3f)
    private fun ringGapPx(): Float = 12f * density * scaleFactor
    private fun padHPx(): Float = 12f * density * scaleFactor
    private fun padVPx(): Float = 9f * density * scaleFactor
    private fun labelHeightPx(): Float = if ((showCpu && showCpuLabel) || (showGpu && showGpuLabel)) {
        13f * density * scaleFactor
    } else {
        0f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val ringCount = (if (showCpu) 1 else 0) + (if (showGpu) 1 else 0)
        if (ringCount == 0) {
            setMeasuredDimension(0, 0)
            return
        }
        val d = ringDiameterPx()
        val desiredW = (padHPx() * 2f + ringCount * d + (ringCount - 1) * ringGapPx()).roundToInt()
        val desiredH = (padVPx() * 2f + d + labelHeightPx()).roundToInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    private fun colorForLoad(baseColor: Int, load: Float): Int {
        return when {
            load >= 92f -> Color.parseColor("#FF5252")
            load >= 80f -> Color.parseColor("#FFA000")
            else -> baseColor
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val ringCount = (if (showCpu) 1 else 0) + (if (showGpu) 1 else 0)
        if (ringCount == 0) return

        val d = ringDiameterPx()
        val stroke = ringStrokePx()
        val gap = ringGapPx()
        val topY = padVPx()
        val totalContentW = ringCount * d + (ringCount - 1) * gap
        var currentLeft = (width - totalContentW) * 0.5f

        val alphaInt = (255 * contentAlpha).roundToInt().coerceIn(0, 255)
        trackPaint.strokeWidth = stroke
        trackPaint.color = Color.argb((60 * contentAlpha).roundToInt(), 255, 255, 255)
        progressPaint.strokeWidth = stroke

        valuePaint.textSize = 11f * density * scaleFactor
        valuePaint.color = Color.argb(alphaInt, 255, 255, 255)
        labelPaint.textSize = 9.5f * density * scaleFactor

        if (showCpu) {
            drawGauge(
                canvas = canvas,
                left = currentLeft,
                top = topY,
                diameter = d,
                stroke = stroke,
                load = cpuLoadPercent,
                baseColor = Color.parseColor("#00B0FF"),
                label = if (showCpuLabel) "CPU" else null,
                alphaInt = alphaInt
            )
            currentLeft += d + gap
        }

        if (showGpu) {
            drawGauge(
                canvas = canvas,
                left = currentLeft,
                top = topY,
                diameter = d,
                stroke = stroke,
                load = gpuLoadPercent,
                baseColor = Color.parseColor("#00E676"),
                label = if (showGpuLabel) "GPU" else null,
                alphaInt = alphaInt
            )
        }
    }

    private fun drawGauge(
        canvas: Canvas,
        left: Float,
        top: Float,
        diameter: Float,
        stroke: Float,
        load: Float,
        baseColor: Int,
        label: String?,
        alphaInt: Int
    ) {
        val halfStroke = stroke * 0.5f
        arcRect.set(
            left + halfStroke,
            top + halfStroke,
            left + diameter - halfStroke,
            top + diameter - halfStroke
        )

        // Track circle
        canvas.drawOval(arcRect, trackPaint)

        // Active progress arc starting from 12 o'clock (-90 deg)
        val hasValidLoad = load >= 0f
        if (hasValidLoad) {
            val clamped = load.coerceIn(0f, 100f)
            val sweep = (clamped / 100f) * 360f
            val activeColor = colorForLoad(baseColor, clamped)
            progressPaint.color = Color.argb(
                alphaInt,
                Color.red(activeColor),
                Color.green(activeColor),
                Color.blue(activeColor)
            )
            if (sweep > 0f) {
                canvas.drawArc(arcRect, -90f, sweep, false, progressPaint)
            }
        }

        // Percentage centered inside the ring
        val cx = left + diameter * 0.5f
        val cy = top + diameter * 0.5f
        val textY = cy - (valuePaint.descent() + valuePaint.ascent()) * 0.5f
        val pctText = if (hasValidLoad) "${load.roundToInt()}%" else "--%"
        canvas.drawText(pctText, cx, textY, valuePaint)

        // Optional label below the ring
        if (label != null) {
            labelPaint.color = Color.argb(
                alphaInt,
                Color.red(baseColor),
                Color.green(baseColor),
                Color.blue(baseColor)
            )
            val labelY = top + diameter + 11f * density * scaleFactor
            canvas.drawText(label, cx, labelY, labelPaint)
        }
    }
}
