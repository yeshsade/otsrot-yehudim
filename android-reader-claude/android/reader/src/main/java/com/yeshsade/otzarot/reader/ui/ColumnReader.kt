// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.RectF
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.github.barteksc.pdfviewer.PDFView
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.data.Columns
import com.yeshsade.otzarot.reader.data.Settings
import com.yeshsade.otzarot.reader.data.StudySize

/**
 * Reading one column on the whole screen (version 3; owner, 2026-12-24). "התאם טור למסך" in the target button's panel, or a long touch on
 * a column (owner, 2026-12-29, in place of three taps), spread it over the screen's width. A button at the bottom then leads from column to column. While studying
 * it is not there (or, by the settings, hardly seen); it comes out strong when the end of the column is reached, and
 * whenever a tap brings the buttons (owner, 2026-12-27). After the last column it leads to the next page of the same
 * study, and after the last page of today to the next study.
 */
class ColumnReader(context: Context, private val ui: Ui, private val pdfView: PDFView, private val settings: Settings, private val host: Host) {
    interface Host {
        /** The study of a page, for a study without columns. */
        fun topic(page: Int): String?
        fun bottomInset(): Int
        fun topInset(): Int
        /** The reader brought the buttons up. */
        fun buttons(): Boolean
        /** The button was used: back to a clean screen. */
        fun used()
        /** The pages are about to move by themselves / have moved to this page. */
        fun moving()
        fun moved(page: Int)
        /** The study after this one in the booklet, on the same day (owner, 2026-12-25): its name and where it starts. */
        fun onward(topicId: String, dayId: String?): Onward?
    }
    /** The next study: its name, its first page, and its first column when its columns are known. */
    class Onward(val name: String, val topicId: String, val page: Int, val column: Columns.Column?)
    private var onward: Onward? = null

    var columns: Columns? = null
        set(v) { field = v; leave() }
    /** The column spread over the screen, while one is. */
    var current: Columns.Column? = null
        private set
    private var animator: ValueAnimator? = null
    private val placing get() = animator != null

    private val words = ui.label("", 18f, ui.colors.buttonInk, true)
    /** "הטור הבא" / "העמוד הבא". */
    private val pill: LinearLayout = ui.row().apply {
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), ui.rounded(ui.colors.button, 26f), null)
        elevation = ui.dp(7).toFloat()
        setPadding(ui.dp(24), 0, ui.dp(20), 0)
        isClickable = true; isFocusable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(words)
        addView(ImageView(context).apply { setImageResource(R.drawable.ic_next_left); imageTintList = ColorStateList.valueOf(ui.colors.buttonInk) },
            LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { marginStart = ui.dp(9) })
        setOnClickListener { onNext() }
    }

    /**
     * Column mode holds the page still sideways (owner, 2026-12-27): only up and down. The key, always beside
     * "הטור הבא", lets it move freely; the next column, or column mode anew, holds it again ("ב").
     */
    private var unlocked = false
    private val key: ImageView = ImageView(context).apply {
        tag = "column_key"
        setImageResource(R.drawable.ic_key)
        scaleType = ImageView.ScaleType.CENTER
        isClickable = true; isFocusable = true
        elevation = ui.dp(7).toFloat()
        setOnClickListener { unlocked = !unlocked; applyLock() }
    }
    private fun applyLock() {
        val locked = current != null && !unlocked
        pdfView.setHorizontalSwipeDisabled(locked)
        // held: the button's own colours; free: the colours turned round, so it shows the page can move sideways
        key.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), ui.rounded(if (locked) ui.colors.button else ui.colors.buttonInk, 26f,
            border = if (locked) null else ui.colors.button), null)
        key.imageTintList = ColorStateList.valueOf(if (locked) ui.colors.buttonInk else ui.colors.button)
        key.contentDescription = key.context.getString(if (locked) R.string.column_unlock else R.string.column_lock)
    }

    /** A small arrow back to the previous column, landing at its end (owner, 2026-12-29); it comes and goes with "הטור הבא". */
    private val back: ImageView = ImageView(context).apply {
        tag = "column_previous"
        setImageResource(R.drawable.ic_next_left); rotation = 180f
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(ui.colors.buttonInk)
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), ui.rounded(ui.colors.button, 22f), null)
        elevation = ui.dp(7).toFloat()
        isClickable = true; isFocusable = true
        contentDescription = context.getString(R.string.column_previous)
        visibility = View.GONE
        setOnClickListener { current?.let { columns?.previous(it) }?.let { host.used(); fit(it, toEnd = true) } }
    }

    /** The arrow back, "הטור הבא" and the key side by side. */
    val button: LinearLayout = ui.row().apply {
        tag = "column_next"
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true; isFocusable = true
        visibility = View.GONE
        addView(back, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply { marginEnd = ui.dp(8) })
        addView(pill, LinearLayout.LayoutParams(-2, -1))
        addView(key, LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)).apply { marginStart = ui.dp(8) })
        setOnClickListener { onNext() }
    }

    init { applyLock() }

    private fun onNext() {
        host.used()
        run {
            val here = current ?: return@run
            columns?.next(here)?.let {
                // on from a grey column: to the head of the next one, which may begin in grey too
                fit(it.column, at = if (here.grey) it.column.head else it.column.top); return@run
            }
            // the study is done: on to the next one, in its first column, or at the size chosen for it
            val o = onward ?: return@run
            if (o.column != null) { fit(o.column); return@run }
            leave()
            val size = settings.studySize(o.topicId, wide())
            if (size != null) restore(size, o.page) else { pdfView.resetZoom(); pdfView.jumpTo(o.page, false) }
        }
    }
    val buttonParams = FrameLayout.LayoutParams(-2, ui.dp(52), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
    /** The end of the study in this column is above the button's place. */
    var ended = false
        private set

    // ---------- fitting ----------

    private fun zoomFor(column: Columns.Column): Float? {
        val (l, r) = column.framed().let { it[0] to it[1] }
        val whole = pdfView.frameRectAtZoom(column.page, RectF(l, column.top, r, column.bottom), 1f) ?: return null
        if (whole.width() <= 0) return null
        return (pdfView.width / whole.width()).coerceIn(1f, pdfView.maxZoom)
    }

    /** Spreads a column over the screen, from the start of its study, or from [at], which comes to [line] on the screen. */
    fun fit(column: Columns.Column, animate: Boolean = true, at: Float = column.top, line: Float? = null, toEnd: Boolean = false) {
        val zoom = zoomFor(column) ?: return
        val (l, r) = column.framed().let { it[0] to it[1] }
        val there = pdfView.frameRectAtZoom(column.page, RectF(l, at, r, maxOf(column.bottom, at + 1)), zoom) ?: return
        current = column; ended = false
        sticky = true; unlocked = false; applyLock()
        val top = host.topInset() + ui.dp(10) - there.top
        val y = when {
            // its last line just above the button; a column shorter than the screen stays at the top
            toEnd -> minOf(top, bottomPlace() - ui.dp(12) - there.bottom)
            line != null -> line - there.top
            else -> top
        }
        go(zoom, pdfView.width / 2f - there.centerX(), y, animate, column.page)
    }

    /** The study of this page has no known columns: the size the reader chose for it last. */
    private fun remembered(): StudySize? = host.topic(pdfView.currentPage)?.let { settings.studySize(it, wide()) }
    private fun wide() = pdfView.width > pdfView.height

    /** What "טור" does here: null — nothing to offer (a file that is no booklet, or a page of no study). */
    fun offer(): ViewPanel.Fit? {
        val c = columns ?: return null
        val page = pdfView.currentPage
        // a column fills the screen: back to the whole page; one that does not (another study, other widths): fit it
        current?.let { column ->
            val zoom = zoomFor(column)
            return if (zoom != null && kotlin.math.abs(pdfView.zoom / zoom - 1f) < .03f) ViewPanel.Fit(on = true, can = true) { wholePage() }
            else ViewPanel.Fit(on = false, can = true) { if (!fitHere()) fit(column) }
        }
        if (c.on(page).isNotEmpty()) return ViewPanel.Fit(on = false, can = true) { fitHere() }
        if (host.topic(page) == null) return null
        val size = remembered()
        if (size != null && kotlin.math.abs(pdfView.zoom / size.zoom - 1f) < .03f) return ViewPanel.Fit(on = true, can = true) { wholePage() }
        return ViewPanel.Fit(on = false, can = size != null) { size?.let { restore(it, page) } }
    }

    /** The column to spread: where the reader is; from the whole page, its first. */
    private fun here(): Columns.Column? {
        val c = columns ?: return null
        val page = pdfView.currentPage
        if (pdfView.zoom < 1.3f) return c.on(page).firstOrNull()
        val point = pdfView.viewToFrame(pdfView.width / 2f, pdfView.height / 2f) ?: return c.on(page).firstOrNull()
        return c.at(point.page, point.x) ?: c.on(page).firstOrNull()
    }

    /** Spreads [here]. While reading, the line in the middle of the screen stays there: nothing runs away. */
    private fun fitHere(animate: Boolean = true): Boolean {
        val column = here() ?: return false
        val middle = pdfView.viewToFrame(pdfView.width / 2f, pdfView.height / 2f)
        if (pdfView.zoom < 1.3f || middle == null || middle.page != column.page) fit(column, animate)
        else fit(column, animate, at = middle.y.coerceAtLeast(column.head), line = pdfView.height / 2f)
        return true
    }

    private fun restore(size: StudySize, page: Int) {
        val frame = pdfView.getFrameSize(page) ?: return
        val x = frame[0] * size.center
        val there = pdfView.frameRectAtZoom(page, RectF(x - 1, 0f, x + 1, frame[1]), size.zoom) ?: return
        go(size.zoom, pdfView.width / 2f - there.centerX(), host.topInset() - there.top, true, page)
    }

    /**
     * Column mode stays on until the reader asks for the whole page (owner, 2026-12-27): back from the progress
     * screen the page opens in its column again, with "הטור הבא".
     */
    var sticky = false
        private set

    /** Back on the pages (from the progress screen): in column mode, the column where the reader is. */
    fun resume() {
        if (!sticky) return
        if (current != null) { follow(); return }
        fitHere(animate = false)
    }

    /** To a study's day from the progress screen: in column mode, its first column, or the size chosen for it. */
    fun goTo(topicId: String, dayId: String?, page: Int) {
        if (sticky) {
            columns?.first(topicId, dayId)?.let { fit(it, animate = false); return }
            settings.studySize(topicId, wide())?.let { leave(); restore(it, page); return }
        }
        leave(); pdfView.jumpTo(page, false)
    }

    fun wholePage() {
        sticky = false
        leave()
        pdfView.resetZoomToFitPageWithAnimation()
    }

    /** No column is spread any more; the page stays as it is. */
    fun leave() { stop(); current = null; refit = null; show(null); applyLock() }

    /** The reader's finger takes over. */
    fun stop() { animator?.let { animator = null; it.cancel(); pdfView.loadPages() } }

    private fun go(zoom: Float, x: Float, y: Float, animate: Boolean, page: Int) {
        stop()
        pdfView.stopMoving()
        host.moving()
        show(null)
        fun end() { pdfView.zoomTo(zoom); pdfView.moveTo(x, y); pdfView.loadPages(); host.moved(page); follow() }
        if (!animate) { end(); return }
        val fromZoom = pdfView.zoom; val fromX = pdfView.currentXOffset; val fromY = pdfView.currentYOffset
        // far away (another page) the way there is only a blur: straight to it
        if (kotlin.math.abs(y - fromY * zoom / fromZoom) > pdfView.height * 3f) { end(); return }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener {
                if (animator !== this) return@addUpdateListener
                val t = it.animatedFraction
                pdfView.zoomTo(fromZoom + (zoom - fromZoom) * t)
                pdfView.moveTo(fromX + (x - fromX) * t, fromY + (y - fromY) * t)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { if (animator === a) { animator = null; end() } }
            })
            start()
        }
    }

    // ---------- while reading ----------

    /** The pages moved, or the frame came or went: which column it is now, and where the button belongs. */
    fun follow() {
        if (placing) return
        var column = current ?: return
        val fit = zoomFor(column) ?: return
        // pinched out to the page: the reader left column mode
        if (pdfView.zoom < fit * .7f) { sticky = false; leave(); return }
        val point = pdfView.viewToFrame(pdfView.width / 2f, pdfView.height / 2f)
        if (point != null) {
            val now = columns?.at(point.page, point.x)
            if (now == null) { show(null); return }
            if (now != column) {
                // into another study, whose columns are of another width: fitted to it once the pages rest (owner, 2026-12-24, "א")
                if (now.topicId != column.topicId || now.dayId != column.dayId) refit = now
                column = now; current = now
            }
            // strong once the last line is above the button, so it never covers what is still being read; at the very
            // end of the file, or where a page is a screen, the page cannot go higher: once the last line is seen
            val end = pdfView.frameRectToView(column.page, RectF(column.left, column.top, column.right, column.bottom))?.bottom ?: Float.MAX_VALUE
            ended = end <= bottomPlace() || end <= pdfView.height + 1f && (settings.singlePage || !pdfView.canScrollVertically(1))
            place()
        }
        back.visibility = if (columns?.previous(column) != null) View.VISIBLE else View.GONE
        show(columns?.next(column), column)
    }

    private fun place() {
        val y = bottomPlace()
        if (button.visibility != View.VISIBLE) { button.translationY = y.toFloat(); target = y; return }
        if (y != target) { target = y; button.animate().translationY(y.toFloat()).setDuration(260).start() }
    }
    private fun bottomPlace() = pdfView.height - host.bottomInset() - ui.dp(52)
    private var target = -1

    private fun show(next: Columns.Next?, from: Columns.Column? = null) {
        if (next == null) {
            // the last column of the study: the button takes the next study's name (owner, 2026-12-25)
            onward = from?.let { host.onward(it.topicId, it.dayId) }
            val o = onward ?: run { away(); return }
            if (words.text != o.name) { words.text = o.name; button.contentDescription = o.name }
            tone()
            return
        }
        onward = null
        val text = button.context.getString(if (next.newPage) R.string.column_next_page else R.string.column_next)
        if (words.text != text) { words.text = text; button.contentDescription = text }
        tone()
    }

    private var tone = 0f
    private fun away() { button.animate().cancel(); tone = 0f; button.visibility = View.GONE }

    /** How much of the button is seen: all of it at the end of the column or after a tap; before that, as chosen in the settings. */
    private fun tone() {
        val want = if (ended || host.buttons()) 1f else if (settings.columnNext == "faint") FAINT else 0f
        if (want == tone && (want == 0f) == (button.visibility != View.VISIBLE)) return
        tone = want
        val from = if (button.visibility == View.VISIBLE) button.alpha else 0f
        button.animate().cancel()
        button.translationY = bottomPlace().toFloat(); target = bottomPlace()
        if (want == 0f && from == 0f) { button.visibility = View.GONE; return }
        button.alpha = from; button.visibility = View.VISIBLE
        button.animate().alpha(want).setDuration(220).withEndAction { if (tone == 0f) button.visibility = View.GONE }.start()
    }

    /** The screen's width changed (the phone was turned): the same column again, from about the same line. */
    fun resized() {
        val column = current ?: return
        val line = lastLine.coerceIn(column.head, maxOf(column.head, column.bottom))
        fit(column, animate = false, at = line)
    }
    private var lastLine = 0f
    /** A column of another study came under the reader's eyes; it is fitted when the pages rest. */
    private var refit: Columns.Column? = null
    fun remember() {
        if (placing) return
        refit?.let { column ->
            refit = null
            val zoom = zoomFor(column)
            if (current == column && zoom != null && kotlin.math.abs(pdfView.zoom / zoom - 1f) >= .03f) {
                val top = pdfView.viewToFrame(pdfView.width / 2f, host.topInset() + ui.dp(12).toFloat())
                fit(column, at = if (top != null && top.page == column.page) top.y.coerceIn(column.head, column.bottom) else column.top)
                return
            }
        }
        val top = pdfView.viewToFrame(pdfView.width / 2f, host.topInset() + ui.dp(12).toFloat()) ?: return
        if (current != null) { if (top.page == current?.page) lastLine = top.y; return }
        // a study without columns: the size the reader settled on
        val c = columns ?: return
        val page = pdfView.currentPage
        if (pdfView.zoom < 1.08f || c.on(page).isNotEmpty()) return
        val topic = host.topic(page) ?: return
        val middle = pdfView.viewToFrame(pdfView.width / 2f, pdfView.height / 2f) ?: return
        val frame = pdfView.getFrameSize(middle.page) ?: return
        if (middle.page == page) settings.keepStudySize(topic, wide(), StudySize(pdfView.zoom, (middle.x / frame[0]).coerceIn(0f, 1f)))
    }

    // ---------- a long touch on a column ----------

    private val slop = ViewConfiguration.get(context).scaledDoubleTapSlop
    private val still = ViewConfiguration.get(context).scaledTouchSlop
    private var taps = 0
    private var lastUp = 0L
    private var downAt = 0L
    private var x = 0f; private var y = 0f

    /** True when this touch ends a third quick tap: it used to fit the column, and now the long touch is explained instead. */
    fun thirdTap(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val near = taps > 0 && event.eventTime - lastUp < ViewConfiguration.getDoubleTapTimeout() && kotlin.math.hypot(event.x - x, event.y - y) < slop
                if (!near) { taps = 0; x = event.x; y = event.y }
                downAt = event.eventTime
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> taps = -9
            MotionEvent.ACTION_UP -> {
                val quick = event.eventTime - downAt < 250 && kotlin.math.hypot(event.x - x, event.y - y) < slop
                taps = if (quick) taps + 1 else 0
                lastUp = event.eventTime
                if (taps == 3) { taps = 0; return true }
            }
        }
        return false
    }

    /** Half a second without moving the finger calls [then]; any move, a second finger or letting go ends the wait. */
    fun watch(event: MotionEvent, allowed: () -> Boolean, then: () -> Unit) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endWatch()
                // the second tap of a double tap is not a long touch
                if (taps > 0 && event.eventTime - lastUp < ViewConfiguration.getDoubleTapTimeout() || !allowed()) return
                holdX = event.x; holdY = event.y
                holding = Runnable { holding = null; then() }.also { pdfView.postDelayed(it, HOLD_MS) }
            }
            MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(event.x - holdX, event.y - holdY) > still) endWatch()
            else -> endWatch()
        }
    }
    fun endWatch() { holding?.let { pdfView.removeCallbacks(it) }; holding = null }
    private var holding: Runnable? = null
    private var holdX = 0f; private var holdY = 0f

    enum class Held { FITTED, ALREADY, NO_COLUMNS, NOTHING }

    /** A long touch at a place in the view: the column there over the whole screen. One that fills it already stays (owner, 2026-12-31). */
    fun held(x: Float, y: Float): Held {
        val c = columns ?: return Held.NOTHING
        val point = pdfView.viewToFrame(x, y) ?: return Held.NOTHING
        val column = c.at(point.page, point.x) ?: return if (host.topic(point.page) != null) Held.NO_COLUMNS else Held.NOTHING
        val zoom = zoomFor(column) ?: return Held.NOTHING
        val same = kotlin.math.abs(pdfView.zoom / zoom - 1f) < .03f
        if (same && current == column) {
            val (l, r) = column.framed().let { it[0] to it[1] }
            val now = pdfView.frameRectToView(column.page, RectF(l, column.top, r, column.bottom))
            if (now != null && kotlin.math.abs(now.centerX() - pdfView.width / 2f) < ui.dp(12)) return Held.ALREADY
        }
        host.used()
        when {
            // on the grey above this week's study: from the head of the column
            pdfView.zoom < 1.3f -> fit(column, at = if (point.y < column.top - 4) column.head else column.top)
            // while reading, the line under the finger stays where it is
            else -> fit(column, at = point.y.coerceAtLeast(column.head), line = y)
        }
        return Held.FITTED
    }

    private companion object { const val FAINT = .2f; const val HOLD_MS = 500L }
}
