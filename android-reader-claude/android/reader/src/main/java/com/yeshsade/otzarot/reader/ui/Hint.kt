// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.yeshsade.otzarot.reader.R

/**
 * One short explanation in the middle of the page, when it is needed (owner, 2026-12-31): a finger touching, and one
 * sentence. It takes no touches — the page under it works as always — and goes at the first touch, or by itself.
 */
@SuppressLint("ViewConstructor")
class Hint(context: Context, private val ui: Ui, text: String, private val long: Boolean) : LinearLayout(context) {
    var shown = false
        private set
    private val going = Runnable { leave() }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = ui.plain(0xF02E2A3D.toInt(), 24f)
        elevation = ui.dp(8).toFloat()
        setPadding(ui.dp(22), ui.dp(16), ui.dp(22), ui.dp(18))
        addView(FrameLayout(context).apply {
            addView(Ring(context), FrameLayout.LayoutParams(-1, -1))
            // the fingertip is in the middle of the ring
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_touch); imageTintList = ColorStateList.valueOf(Color.WHITE)
                translationY = ui.dp(14).toFloat()
            }, FrameLayout.LayoutParams(ui.dp(52), ui.dp(52), Gravity.CENTER))
        }, LayoutParams(ui.dp(96), ui.dp(96)))
        addView(ui.label(text, 18f, Color.WHITE, true).apply { gravity = Gravity.CENTER; textDirection = TEXT_DIRECTION_LOCALE; setLineSpacing(0f, 1.15f) },
            LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        contentDescription = text
    }

    fun show(frame: FrameLayout) {
        shown = true
        alpha = 0f
        frame.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { setMargins(ui.dp(36), 0, ui.dp(36), 0) })
        animate().alpha(1f).setDuration(250).start()
        postDelayed(going, STAY_MS)
    }

    fun leave() {
        if (!shown) return
        shown = false
        removeCallbacks(going)
        animate().alpha(0f).setDuration(200).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
    }

    /** A ring that grows from the fingertip: quickly for a touch; for a long one it fills slowly round. */
    private inner class Ring(context: Context) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(3.5f).toFloat(); strokeCap = Paint.Cap.ROUND; color = 0xFFC5B8FF.toInt() }
        private val start = android.os.SystemClock.uptimeMillis()
        override fun onDraw(canvas: Canvas) {
            val t = (android.os.SystemClock.uptimeMillis() - start) % 1800 / 1800f
            val cx = width / 2f; val cy = height / 2f - ui.dp(6); val most = ui.dp(34).toFloat()
            if (long) {
                line.alpha = 70; canvas.drawCircle(cx, cy, most, line)
                line.alpha = 255; canvas.drawArc(cx - most, cy - most, cx + most, cy + most, -90f, 360f * (t / .7f).coerceAtMost(1f), false, line)
            } else {
                val p = (t / .6f).coerceAtMost(1f)
                line.alpha = (255 * (1f - p)).toInt(); canvas.drawCircle(cx, cy, most * (.25f + .75f * p), line)
            }
            if (shown) postInvalidateOnAnimation()
        }
    }

    private companion object { const val STAY_MS = 7_000L }
}
