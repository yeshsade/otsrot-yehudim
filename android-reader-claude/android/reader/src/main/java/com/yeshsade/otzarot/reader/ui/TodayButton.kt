// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.data.DayTopics

/**
 * The target button (owner, 2026-12-22): an arrow that hit the target. While studying it is not there at all; a tap on
 * the page brings it, in every file, and in a booklet it also comes for a few seconds while the reader skips through it,
 * at the start of a day and on the first opening of the day (owner, 2026-12-27). It opens what belongs to studying
 * ([Listener.menu]); from there the day's topics roll out of it. The layer lets every other touch through to the page;
 * while the list is open, a touch outside only closes it.
 */
@SuppressLint("ViewConstructor")
class TodayButton(context: Context, private val ui: Ui, private val onLeft: Boolean, private val listener: Listener) : FrameLayout(context) {
    interface Listener {
        /** The day's name and its topics now; null when there is nothing to offer. */
        fun topics(): Pair<String, List<DayTopics.Entry>>?
        /** The topic of the page on the screen, if any (marked in the list). */
        fun current(): String?
        fun go(entry: DayTopics.Entry)
        /** The button was tapped: what belongs to studying opens beside it. */
        fun menu(button: View)
        /** The reader brought the buttons up: this one stays with them. */
        fun held(): Boolean
        fun opened()
        fun closed()
        /** Pixels taken at the bottom by the reading bar and the bubble above it, and at the top by the top bar. */
        fun bottomInset(): Int
        fun topInset(): Int
    }

    private val icon = ImageView(context).apply { setImageResource(R.drawable.ic_target) }
    private val button = FrameLayout(context).apply {
        tag = "today_button"
        contentDescription = context.getString(R.string.study_options)
        isClickable = true; isFocusable = true
        addView(icon, LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER))
        setOnClickListener { if (open) close() else listener.menu(this) }
        visibility = View.GONE
    }
    private var panel: View? = null
    private val restLater = Runnable { rest() }
    val open get() = panel != null
    val shown get() = button.visibility == View.VISIBLE
    /** Standing out now, or on its way to it (for tests). */
    var bright = false
        private set

    init { addView(button, LayoutParams(ui.dp(SIZE), ui.dp(SIZE))); paint() }

    private fun paint() {
        button.background = RippleDrawable(ColorStateList.valueOf(0x33888888), ui.rounded(ui.colors.button, SIZE / 2f), null)
        button.elevation = ui.dp(5).toFloat()
        icon.imageTintList = ColorStateList.valueOf(ui.colors.buttonInk)
    }

    /** The buttons of the page came or went. */
    fun follow() { if (listener.held()) { removeCallbacks(restLater); if (!open) turn(true) } else rest() }

    /** What it opened is up: it stays. */
    fun hold() = removeCallbacks(restLater)
    fun letGo() { removeCallbacks(restLater); if (!listener.held()) postDelayed(restLater, AFTER_CLOSE_MS) }

    /** Stands out for [millis] more. */
    fun show(millis: Long) {
        if (open || listener.topics() == null) return
        removeCallbacks(restLater)
        turn(true)
        if (!listener.held()) postDelayed(restLater, millis)
    }

    /** Away from the page, unless the reader brought the buttons up. */
    fun rest() {
        removeCallbacks(restLater)
        close(); removeCallbacks(restLater)
        turn(listener.held())
    }

    private fun turn(on: Boolean) {
        if (on == bright && (on || !shown)) { if (on) place(); return }
        bright = on
        button.animate().cancel()
        if (on) {
            place()
            if (!shown) { button.alpha = 0f; button.visibility = View.VISIBLE }
            button.animate().alpha(1f).setDuration(200).withEndAction(null).start()
        } else button.animate().alpha(0f).setDuration(250).withEndAction { if (!bright) button.visibility = View.GONE }.start()
    }

    /** Another file is opening. */
    fun gone() {
        close(); removeCallbacks(restLater)
        button.animate().cancel()
        bright = false
        button.visibility = View.GONE
    }

    private fun side() = if (onLeft) Gravity.LEFT else Gravity.RIGHT

    private fun place() {
        (button.layoutParams as LayoutParams).apply {
            gravity = Gravity.BOTTOM or side()
            setMargins(ui.dp(EDGE), 0, ui.dp(EDGE), listener.bottomInset())
        }
        button.requestLayout()
    }

    /** The day's topics roll out of the button. */
    fun openList() {
        val (day, topics) = listener.topics() ?: return
        removeCallbacks(restLater)
        button.animate().cancel()
        place()
        button.alpha = 1f; button.visibility = View.VISIBLE; bright = true
        val now = listener.current()
        val rows = ui.column().apply { setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(8)) }
        topics.forEach { entry ->
            val here = entry.topicId == now
            rows.addView(ui.label(entry.label, 17f, if (here) ui.colors.accent else ui.colors.ink, true).apply {
                minimumHeight = ui.dp(44)
                setPadding(ui.dp(16), ui.dp(2), ui.dp(16), ui.dp(2))
                textDirection = View.TEXT_DIRECTION_LOCALE
                isClickable = true; isFocusable = true
                tag = "today_" + entry.topicId
                background = RippleDrawable(ColorStateList.valueOf(0x22888888),
                    if (here) ui.rounded(ui.colors.selection, 13f) else null, ui.rounded(-1, 13f))
                setOnClickListener { close(); rest(); listener.go(entry) }
            }, android.widget.LinearLayout.LayoutParams(-1, -2))
        }
        val box = ui.column().apply {
            tag = "today_list"
            background = ui.rounded(ui.colors.card, 24f, border = ui.colors.border)
            elevation = ui.dp(10).toFloat()
            isClickable = true
            addView(ui.label(day, 14f, ui.colors.accent, true).apply { setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(4)) })
            addView(ScrollView(context).apply {
                // a list longer than the screen fades at its end, so it is seen that there is more
                isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(ui.dp(36)); isScrollbarFadingEnabled = false
                addView(rows)
            }, android.widget.LinearLayout.LayoutParams(-1, -2))
        }
        val bottom = listener.bottomInset() + ui.dp(SIZE) + ui.dp(10)
        // never taller than the room above the button; a longer list scrolls
        val room = (height - bottom - listener.topInset() - ui.dp(8)).coerceAtLeast(ui.dp(120))
        val width = minOf(ui.dp(230), width - 2 * ui.dp(EDGE))
        box.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST))
        val tall = box.measuredHeight
        addView(box, LayoutParams(width, tall, Gravity.BOTTOM or side()).apply { setMargins(ui.dp(EDGE), 0, ui.dp(EDGE), bottom) })
        panel = box
        // it rolls out of the button
        box.pivotY = tall.toFloat()
        box.pivotX = if (onLeft) ui.dp(SIZE) / 2f else width - ui.dp(SIZE) / 2f
        box.scaleY = .05f; box.scaleX = .4f; box.alpha = 0f
        box.animate().scaleY(1f).scaleX(1f).alpha(1f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        listener.opened()
    }

    /** Closes the list; true if it was open. */
    fun close(): Boolean {
        val box = panel ?: return false
        panel = null
        box.animate().scaleY(.05f).scaleX(.4f).alpha(0f).setDuration(160).withEndAction { (box.parent as? ViewGroup)?.removeView(box) }.start()
        letGo()
        listener.closed()
        return true
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = open && event.actionMasked == MotionEvent.ACTION_DOWN && outside(event)

    /** Only while the list is open: a touch beside it closes it, and the page stays as it is. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!open) return closing.also { if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) closing = false }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { closing = true; close() }
        return true
    }
    private var closing = false

    private fun outside(event: MotionEvent) = listOfNotNull(panel, button).none {
        event.x >= it.left && event.x < it.right && event.y >= it.top && event.y < it.bottom
    }

    override fun onDetachedFromWindow() { removeCallbacks(restLater); super.onDetachedFromWindow() }

    companion object {
        const val SIZE = 60
        const val EDGE = 18
        /** How long it stays after the reader stops skipping, at a day's start, and on the first opening of the day. */
        const val SKIP_MS = 4_000L
        const val DAY_START_MS = 6_000L
        const val FIRST_MS = 10_000L
        const val AFTER_CLOSE_MS = 3_000L
    }
}
