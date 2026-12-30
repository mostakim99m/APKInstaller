package com.apkinstaller.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import com.apkinstaller.app.Ui.col
import com.apkinstaller.app.Ui.dp
import com.apkinstaller.app.Ui.dpf
import kotlin.math.exp

/** The app's icon inside a ring: it turns while waiting, fills with the progress, and ends with a tick or a cross. */
class Ring(c: Context, private val icon: Drawable?) : View(c) {
    enum class Mode { WAIT, PROGRESS, DONE, FAILED }

    var mode = Mode.WAIT
        set(v) { if (field != v) { field = v; badge = 0f; last = 0L; invalidate() } }

    /** 0 to 1, used in [Mode.PROGRESS]. */
    var part = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val mark = Path()
    private var sweep = 0f   // how much of the ring is drawn, 0 to 1
    private var angle = 0f   // where it starts, in degrees from the top
    private var badge = 0f   // the tick or cross growing in, 0 to 1
    private var last = 0L

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(SIZE), context.dp(SIZE))

    /** Moves everything one frame on. Returns false when nothing is left to move. */
    private fun move(): Boolean {
        val target = when (mode) { Mode.WAIT -> 0.25f; Mode.PROGRESS -> part; else -> 1f }
        val ended = mode == Mode.DONE || mode == Mode.FAILED
        if (!ValueAnimator.areAnimatorsEnabled()) { // the person turned animations off
            sweep = target; angle = 0f; badge = if (ended) 1f else 0f
            return false
        }
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceAtMost(0.05f)
        last = now
        val ease = 1f - exp(-dt * if (ended) 9f else 7f)
        sweep += (target - sweep) * ease
        if (mode == Mode.WAIT) angle = (angle + dt * 300f) % 360f
        else if (angle > 0f) angle = (angle + (360f - angle) * ease).let { if (it > 359.5f) 0f else it }
        if (ended && sweep > 0.97f) badge = (badge + dt / 0.32f).coerceAtMost(1f)
        return mode == Mode.WAIT || angle > 0f || kotlin.math.abs(target - sweep) > 0.001f || (ended && badge < 1f)
    }

    override fun onDraw(canvas: Canvas) {
        val more = move()
        val c = width / 2f
        val line = context.dpf(6f)
        val r = c - line
        val end = context.col(if (mode == Mode.FAILED) R.color.bad else R.color.good)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = context.col(R.color.chip)
        canvas.drawCircle(c, c, r, paint)
        paint.color = if (badge > 0f) end else context.col(R.color.accent)
        if (sweep > 0.002f) canvas.drawArc(c - r, c - r, c + r, c + r, angle - 90f, sweep * 360f, false, paint)

        val half = context.dp(ICON) / 2
        icon?.setBounds((c - half).toInt(), (c - half).toInt(), (c + half).toInt(), (c + half).toInt())
        icon?.draw(canvas)

        if (badge > 0f) {
            // grows a little past its size and settles
            val t = badge - 1f
            val s = t * t * (2.7f * t + 1.7f) + 1f
            val at = c + r * 0.707f
            canvas.save()
            canvas.scale(s, s, at, at)
            val b = context.dpf(17f)
            paint.style = Paint.Style.FILL
            paint.color = context.col(R.color.bg)
            canvas.drawCircle(at, at, b + context.dpf(4f), paint)
            paint.color = end
            canvas.drawCircle(at, at, b, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = context.dpf(3f)
            paint.color = context.col(R.color.bg)
            mark.reset()
            val u = context.dpf(1f)
            if (mode == Mode.DONE) { mark.moveTo(at - 7 * u, at + 0.5f * u); mark.lineTo(at - 2 * u, at + 5.5f * u); mark.lineTo(at + 7 * u, at - 5 * u) }
            else { mark.moveTo(at - 5 * u, at - 5 * u); mark.lineTo(at + 5 * u, at + 5 * u); mark.moveTo(at + 5 * u, at - 5 * u); mark.lineTo(at - 5 * u, at + 5 * u) }
            canvas.drawPath(mark, paint)
            canvas.restore()
        }
        if (more) postInvalidateOnAnimation() else last = 0L
    }

    private companion object {
        const val SIZE = 156
        const val ICON = 76
    }
}
