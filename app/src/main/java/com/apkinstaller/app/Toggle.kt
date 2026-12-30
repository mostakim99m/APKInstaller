package com.apkinstaller.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.dpf

/** An on/off switch that is easy to tell apart in both themes: outlined with a small dot when off, filled when on. */
class Toggle(c: Context, on: Boolean) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var at = if (on) 1f else 0f

    var on = on
        set(v) {
            if (field == v) return
            field = v
            ValueAnimator.ofFloat(at, if (v) 1f else 0f).apply {
                duration = 140
                addUpdateListener { at = it.animatedValue as Float; invalidate() }
            }.start()
        }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(50), context.dp(30))

    override fun onDraw(canvas: Canvas) {
        val line = context.dpf(2f)
        val h = height.toFloat()
        val w = width.toFloat()
        val r = h / 2
        paint.style = Paint.Style.FILL
        paint.color = context.col(if (on) R.color.accent else R.color.chip)
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        if (!on) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            paint.color = context.col(R.color.muted)
            canvas.drawRoundRect(line / 2, line / 2, w - line / 2, h - line / 2, r - line / 2, r - line / 2, paint)
            paint.style = Paint.Style.FILL
        }
        paint.color = context.col(if (on) R.color.on_accent else R.color.muted)
        canvas.drawCircle(r + (w - h) * at, r, context.dpf(8f) + context.dpf(3f) * at, paint)
    }
}
