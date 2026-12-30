/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Lightweight hardware-accelerated custom View that renders a live rolling FPS history
 * line/area chart inside the Chart overlay style.
 */
class LiveFpsChartView(context: Context) : View(context) {

    companion object {
        private const val MAX_SAMPLES = 40
    }

    private val density = resources.displayMetrics.density
    private val samples = ArrayDeque<Int>(MAX_SAMPLES)

    private var lineColor: Int = Color.GREEN
    private var contentAlpha: Float = 1.0f
    private var scaleFactor: Float = 1.0f

    private val linePath = Path()
    private val fillPath = Path()

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f * density
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
        textSize = 8.5f * density
    }

    private var cachedShaderColor = 0
    private var cachedShaderHeight = -1f
    private var cachedShaderAlpha = -1f

    fun pushSample(fps: Int) {
        val clamped = fps.coerceAtLeast(0)
        if (samples.size >= MAX_SAMPLES) {
            samples.removeFirst()
        }
        samples.addLast(clamped)
        invalidate()
    }

    fun clearSamples() {
        samples.clear()
        invalidate()
    }

    fun updateStyle(accentColor: Int, textSizeSp: Float, alpha: Float) {
        val newScale = (textSizeSp / 14f).coerceIn(0.75f, 1.6f)
        val sizeChanged = newScale != scaleFactor
        scaleFactor = newScale
        lineColor = accentColor
        contentAlpha = alpha.coerceIn(0.2f, 1.0f)
        linePaint.strokeWidth = 1.8f * density * scaleFactor.coerceAtMost(1.3f)
        labelPaint.textSize = 8.5f * density * scaleFactor.coerceIn(0.85f, 1.25f)
        if (sizeChanged) {
            requestLayout()
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (156f * density * scaleFactor).roundToInt()
        val desiredHeight = (46f * density * scaleFactor).roundToInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    private fun computeYCeiling(maxSample: Int): Int {
        return when {
            maxSample <= 60 -> 60
            maxSample <= 90 -> 90
            maxSample <= 120 -> 120
            maxSample <= 144 -> 144
            maxSample <= 165 -> 165
            else -> (ceil(maxSample / 30.0).toInt() * 30)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padLeft = 3f * density
        val padRight = 5f * density
        val padTop = 5f * density
        val padBottom = 4f * density
        val chartW = (w - padLeft - padRight).coerceAtLeast(1f)
        val chartH = (h - padTop - padBottom).coerceAtLeast(1f)

        val maxSample = samples.maxOrNull() ?: 60
        val yMax = computeYCeiling(maxSample).toFloat()

        // Draw subtle dashed reference lines (top ceiling & midpoint)
        gridPaint.color = Color.argb((48 * contentAlpha).roundToInt(), 255, 255, 255)
        canvas.drawLine(padLeft, padTop, w - padRight, padTop, gridPaint)
        val midY = padTop + chartH * 0.5f
        canvas.drawLine(padLeft, midY, w - padRight, midY, gridPaint)

        // Draw compact ceiling label in top-right corner
        labelPaint.color = Color.argb((140 * contentAlpha).roundToInt(), 220, 228, 240)
        canvas.drawText(
            yMax.toInt().toString(),
            w - padRight,
            padTop + labelPaint.textSize * 0.9f,
            labelPaint
        )

        if (samples.isEmpty()) return

        val r = Color.red(lineColor)
        val g = Color.green(lineColor)
        val b = Color.blue(lineColor)
        val strokeAlpha = (255 * contentAlpha).roundToInt().coerceIn(0, 255)
        linePaint.color = Color.argb(strokeAlpha, r, g, b)

        if (cachedShaderColor != lineColor || cachedShaderHeight != h || cachedShaderAlpha != contentAlpha) {
            fillPaint.shader = LinearGradient(
                0f, padTop, 0f, h - padBottom,
                Color.argb((84 * contentAlpha).roundToInt(), r, g, b),
                Color.argb((6 * contentAlpha).roundToInt(), r, g, b),
                Shader.TileMode.CLAMP
            )
            cachedShaderColor = lineColor
            cachedShaderHeight = h
            cachedShaderAlpha = contentAlpha
        }

        linePath.reset()
        fillPath.reset()

        val count = samples.size
        val stepX = chartW / (MAX_SAMPLES - 1).coerceAtLeast(1)
        // Right-align points so the live stream flows smoothly from right to left
        val startX = padLeft + chartW - (count - 1) * stepX

        var lastX = startX
        var lastY = padTop + chartH

        for (i in 0 until count) {
            val value = samples[i].toFloat().coerceIn(0f, yMax)
            val x = startX + i * stepX
            val y = padTop + chartH * (1f - (value / yMax))
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, padTop + chartH)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }

        if (count > 1) {
            fillPath.lineTo(lastX, padTop + chartH)
            fillPath.close()
            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(linePath, linePaint)
        }

        // Draw crisp indicator dot on the latest FPS sample
        val dotRadius = 2.6f * density * scaleFactor.coerceIn(0.85f, 1.25f)
        dotHaloPaint.color = Color.argb((90 * contentAlpha).roundToInt(), r, g, b)
        dotPaint.color = Color.argb(strokeAlpha, r, g, b)
        canvas.drawCircle(lastX, lastY, dotRadius * 1.9f, dotHaloPaint)
        canvas.drawCircle(lastX, lastY, dotRadius, dotPaint)
    }
}
