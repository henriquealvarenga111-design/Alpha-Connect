package com.wantu.fnb48companion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

class HueWheelView(context: Context) : View(context) {
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * resources.displayMetrics.density
        color = Color.WHITE
    }
    private val markerShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = Color.BLACK
    }
    private var hue = 210f
    private var saturation = 0.75f
    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    var onColorChanged: (() -> Unit)? = null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        cx = width / 2f
        cy = height / 2f
        radius = min(width, height) * 0.43f
        if (radius <= 0f) return
        wheelPaint.shader = SweepGradient(cx, cy, intArrayOf(
            Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE,
            Color.MAGENTA, Color.RED
        ), null)
        canvas.drawCircle(cx, cy, radius, wheelPaint)
        whitePaint.shader = RadialGradient(cx, cy, radius,
            intArrayOf(Color.WHITE, Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, whitePaint)
        val angle = Math.toRadians(hue.toDouble())
        val markerRadius = radius * saturation
        val mx = cx + kotlin.math.cos(angle).toFloat() * markerRadius
        val my = cy + kotlin.math.sin(angle).toFloat() * markerRadius
        canvas.drawCircle(mx, my, 12f * resources.displayMetrics.density, markerShadow)
        canvas.drawCircle(mx, my, 10f * resources.displayMetrics.density, markerPaint)
    }

    fun selectedColor(value: Float = 1f): Int = Color.HSVToColor(floatArrayOf(hue, saturation, value.coerceIn(0.01f, 1f)))

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val dx = event.x - cx
                val dy = event.y - cy
                val distance = sqrt(dx * dx + dy * dy)
                hue = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                saturation = (distance / radius).coerceIn(0f, 1f)
                invalidate()
                onColorChanged?.invoke()
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
