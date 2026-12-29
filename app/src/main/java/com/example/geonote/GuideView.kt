package com.example.geonote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Grid, level line and countdown over the preview. None of it is saved in photos. */
class GuideView(context: Context) : View(context) {
    var ratio = 3f / 4f
        set(value) { field = value; invalidate() }
    var grid = false
        set(value) { field = value; invalidate() }
    var level: Float? = null
        set(value) { field = value; invalidate() }
    var countdown = 0
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = minOf(width.toFloat(), height * ratio)
        val h = w / ratio
        val x = (width - w) / 2
        val y = (height - h) / 2
        if (grid) {
            paint.color = Color.argb(150, 255, 255, 255)
            paint.strokeWidth = context.dp(1).toFloat()
            for (i in 1..2) {
                canvas.drawLine(x + w * i / 3, y, x + w * i / 3, y + h, paint)
                canvas.drawLine(x, y + h * i / 3, x + w, y + h * i / 3, paint)
            }
        }
        level?.let {
            paint.color = if (kotlin.math.abs(it) < 1.5f) Color.GREEN else Color.WHITE
            paint.strokeWidth = context.dp(2).toFloat()
            canvas.save()
            canvas.rotate(it, width / 2f, height / 2f)
            canvas.drawLine(width * 0.3f, height / 2f, width * 0.7f, height / 2f, paint)
            canvas.restore()
        }
        if (countdown > 0) {
            paint.color = Color.WHITE
            paint.textSize = context.dp(96).toFloat()
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(countdown.toString(), width / 2f, height / 2f, paint)
        }
    }
}
