package com.antigravity.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.antigravity.android.core.vnc.RfbFramebuffer

/**
 * Pure Android View that renders live [RfbFramebuffer] bitmaps from the VNC server
 * and forwards touch coordinates as remote pointer taps.
 */
class VncSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var onPointerTap: ((x: Int, y: Int) -> Unit)? = null

    private var framebuffer: RfbFramebuffer? = null
    private var bitmap: Bitmap? = null
    private var lastTapX: Float = -1f
    private var lastTapY: Float = -1f

    private val gridPaint = Paint().apply {
        color = Color.parseColor("#132238")
        strokeWidth = 2f
    }
    private val tapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val dstRect = Rect()

    fun updateFramebuffer(fb: RfbFramebuffer?) {
        framebuffer = fb
        bitmap = fb?.let {
            if (it.width > 0 && it.height > 0 && it.pixels.size == it.width * it.height) {
                Bitmap.createBitmap(it.pixels, it.width, it.height, Bitmap.Config.ARGB_8888)
            } else {
                null
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#080B12"))

        val bmp = bitmap
        if (bmp != null) {
            dstRect.set(0, 0, width, height)
            canvas.drawBitmap(bmp, null, dstRect, null)
            return
        }

        // Cyberpunk grid backdrop when waiting for live VNC stream
        val step = 96f
        var x = 0f
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += step
        }
        var y = 0f
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }
        if (lastTapX >= 0f && lastTapY >= 0f) {
            canvas.drawCircle(lastTapX, lastTapY, 16f, tapPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            lastTapX = event.x
            lastTapY = event.y
            val fb = framebuffer
            if (fb != null && width > 0 && height > 0) {
                val remoteX = ((event.x / width) * fb.width).toInt()
                val remoteY = ((event.y / height) * fb.height).toInt()
                onPointerTap?.invoke(remoteX, remoteY)
            }
            invalidate()
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
