// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.ReaderApp
import com.yeshsade.otzarot.reader.app
import com.yeshsade.otzarot.reader.data.PageMode
import com.yeshsade.otzarot.reader.data.ZoomSteps

/**
 * What the arrow in the top bar opens (owner, 2026-12-24: "במקום הירח יהיה חץ ללמטה. לחיצה פותחת אפשרויות"; 2026-12-25:
 * "חץ שלוחצים עליו ונופל רשימה של כדורים וליד כל אחד כתוב השם"): balls falling from the arrow, each with its name
 * written in the air beside it; a tap on a ball opens its choices under the name. On the reading screen the arrow holds
 * only the theme, and what belongs to studying rises from the target button (owner, 2026-12-27): the day's topics, the
 * column, the distance (minus, plus) and the background colour. On the other screens: night, and the theme. A touch
 * beside them only closes them.
 */
@SuppressLint("ViewConstructor", "RtlHardcoded")
class ViewPanel private constructor(private val activity: Activity, private val ui: Ui, private val arrow: View,
                                    /** The balls rise from the button, at the bottom of the screen, instead of falling. */
                                    private val rising: Boolean = false,
                                    /** The button is at the right edge: the balls at the right, their names left of them. */
                                    private val atRight: Boolean = false,
                                    private val closed: () -> Unit) : FrameLayout(activity) {
    /** "התאם טור למסך": one column on the whole screen, and back to the whole page. [can] false: this study's size is not known yet. */
    class Fit(val on: Boolean, val can: Boolean, val tap: () -> Unit)
    /** The page's size on the reading screen. */
    interface Zoom { val now: Float; val max: Float; fun to(zoom: Float) }

    /** The screen behind the balls darkens a little, so the words written in the air can be read. */
    private val shade = View(activity).apply { setBackgroundColor(0x1F141028) }
    /** The circles, one under the other, falling from the arrow (owner, 2026-12-25: flat, small, in the theme's colour). */
    private val box = ui.column().apply { tag = "view_panel"; layoutDirection = View.LAYOUT_DIRECTION_LTR; clipChildren = false; clipToPadding = false }
    private val items = mutableListOf<LinearLayout>()
    private val narrow = activity.resources.configuration.screenWidthDp < 420

    private fun open() {
        // a screen just built: the arrow has no place yet, so the circles would fall from the wrong side
        if (!arrow.isLaidOut || arrow.width == 0) { arrow.post { if (open && parent == null) open() }; return }
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val at = IntArray(2); arrow.getLocationInWindow(at)
        // the top bar may still be sliding in: the balls belong where the arrow will rest
        var up: View? = arrow
        while (up != null) { at[1] -= up.translationY.toInt(); up = up.parent as? View }
        val home = IntArray(2); content.getLocationInWindow(home)
        val below = at[1] - home[1] + arrow.height
        clipChildren = false
        if (rising) {
            addView(shade, LayoutParams(-1, -1))
            // a low screen (a phone lying down) has no room for all of them: they scroll
            val roll = object : ScrollView(activity) {
                @SuppressLint("ClickableViewAccessibility")
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    if (canScrollVertically(1) || canScrollVertically(-1)) return super.onTouchEvent(event)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
                    return true
                }
            }.apply { isVerticalScrollBarEnabled = false; clipToPadding = false; clipChildren = false; overScrollMode = OVER_SCROLL_NEVER; isFillViewport = false }
            box.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), 0)
            roll.addView(box, FrameLayout.LayoutParams(-2, -2))
            val edge = if (atRight) content.width - (at[0] - home[0]) - arrow.width / 2 else at[0] - home[0] + arrow.width / 2
            addView(roll, LayoutParams(-2, -2, Gravity.BOTTOM or if (atRight) Gravity.RIGHT else Gravity.LEFT).apply {
                val side = (edge - ui.dp(BALL / 2) - ui.dp(8)).coerceAtLeast(0)
                if (atRight) rightMargin = side else leftMargin = side
                bottomMargin = content.height - (at[1] - home[1]); topMargin = ui.dp(34)
            })
        } else {
        addView(shade, LayoutParams(-1, -1, Gravity.TOP or Gravity.LEFT).apply { topMargin = below + ui.dp(6) })
        addView(box, LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = (at[0] - home[0] + arrow.width / 2 - ui.dp(BALL / 2)).coerceAtLeast(ui.dp(8)); topMargin = below + ui.dp(14)
        })
        }
        // above everything on the screen, whatever its height
        elevation = ui.dp(20).toFloat(); outlineProvider = null
        content.addView(this, LayoutParams(-1, -1))
        if (!rising) arrow.animate().rotation(180f).setDuration(160).start()
        shade.alpha = 0f; shade.animate().alpha(1f).setDuration(180).start()
        items.forEachIndexed { i, row ->
            val turn = if (rising) items.size - 1 - i else i
            row.translationY = ui.dp(40f).toFloat() * (turn + 1) * (if (rising) 1 else -1); row.alpha = 0f
            row.animate().translationY(0f).alpha(1f).setStartDelay(30L * turn).setDuration(220)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    fun close() {
        if (parent == null || !open) return
        open = false
        if (!rising) arrow.animate().rotation(0f).setDuration(160).start()
        animate().alpha(0f).setDuration(140).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
        closed()
    }
    var open = true
        private set

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
        return true
    }

    /** Dark words, for a white label or panel. */
    private fun air(words: String, size: Float, bold: Boolean = true) = ui.label(words, size, INK, bold).apply {
        textDirection = View.TEXT_DIRECTION_LOCALE
    }

    /** A white rounded label or panel, a little above the page (owner, 2026-12-25: the name inside a white label). */
    private fun chip(view: View, radius: Float = 16f, h: Int = 14, v: Int = 6) = view.apply {
        background = GradientDrawable().apply { setColor(0xF7FFFFFF.toInt()); cornerRadius = ui.dp(radius).toFloat() }
        elevation = ui.dp(3f).toFloat()
        setPadding(ui.dp(h), ui.dp(v), ui.dp(h), ui.dp(v))
    }

    /** A ball with something on it: an icon, a letter or a sign. */
    private fun ball(size: Int, on: Boolean, inside: View) = FrameLayout(activity).apply {
        background = Ball(ui.dp(1f).toFloat(), on, if (size >= BALL) ui.colors.button else Looks.mix(ui.colors.button, Color.WHITE, .18f))
        elevation = ui.dp(if (size >= BALL) 5f else 3f).toFloat()
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        addView(inside, LayoutParams(-2, -2, Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(ui.dp(size), ui.dp(size))
    }

    private fun icon(resource: Int, size: Int) = ImageView(activity).apply {
        setImageResource(resource); imageTintList = ColorStateList.valueOf(Color.WHITE)
        layoutParams = LayoutParams(ui.dp(size), ui.dp(size))
    }

    /**
     * One ball and its name beside it. A ball with [options] opens them under its name (and closes the others); a ball
     * without them does its work at once.
     */
    private fun item(name: String, words: String, inside: View, on: Boolean = false, enabled: Boolean = true,
                     options: View? = null, tap: (() -> Unit)? = null): LinearLayout {
        val row = ui.row().apply {
            layoutDirection = if (atRight) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR; gravity = Gravity.TOP
            clipChildren = false; clipToPadding = false
            setPadding(0, 0, 0, ui.dp(14))
        }
        val ballView = ball(BALL, on, inside).apply {
            tag = name; contentDescription = words; isSelected = on; isClickable = true; isFocusable = true
            isEnabled = enabled; alpha = if (enabled) 1f else .45f
        }
        // labels start right beside the circle, on the left, in every language
        val side = ui.column().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; gravity = if (atRight) Gravity.RIGHT else Gravity.LEFT; clipChildren = false; clipToPadding = false; setPadding(ui.dp(if (atRight) 8 else 12), ui.dp(9), ui.dp(if (atRight) 12 else 8), ui.dp(4)) }
        val label = chip(air(words, 16f)).apply { isClickable = enabled; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        side.addView(label, LinearLayout.LayoutParams(-2, -2))
        options?.let { chip(it, 22f, 10, 8); it.visibility = View.GONE; side.addView(it, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(10) }) }
        val act = {
            if (options != null) {
                val show = options.visibility != View.VISIBLE
                items.forEach { other -> (other.getTag(R.id.view_panel_options) as? View)?.visibility = View.GONE; (other.getChildAt(0)?.background as? Ball)?.ring = false; other.getChildAt(0)?.invalidate() }
                options.visibility = if (show) View.VISIBLE else View.GONE
                (ballView.background as? Ball)?.ring = show || on; ballView.invalidate()
            } else tap?.invoke()
        }
        if (enabled) { ballView.setOnClickListener { act() }; label.setOnClickListener { act() } }
        row.setTag(R.id.view_panel_options, options)
        row.addView(ballView)
        row.addView(side, LinearLayout.LayoutParams(-2, -2))
        items += row
        box.addView(row, LinearLayout.LayoutParams(-2, -2).apply { gravity = if (atRight) Gravity.RIGHT else Gravity.LEFT })
        return row
    }

    /** Several small balls with their names under them, in as many rows as the screen needs. */
    private fun choices(count: Int, cell: Int, make: (Int) -> View): View {
        val perRow = if (narrow) minOf(count, maxOf(3, (activity.resources.configuration.screenWidthDp - 120) / cell)) else count
        val all = ui.column()
        (0 until count).chunked(perRow).forEachIndexed { n, some ->
            val line = ui.row().apply { layoutDirection = View.LAYOUT_DIRECTION_LOCALE; gravity = Gravity.TOP; if (n > 0) setPadding(0, ui.dp(8), 0, 0) }
            some.forEach { line.addView(make(it), LinearLayout.LayoutParams(ui.dp(cell), -2)) }
            all.addView(line)
        }
        return all
    }

    /** The list, the settings: night, and the theme. */
    private fun fillApp() {
        val settings = activity.app.settings
        item("view_night", activity.getString(R.string.view_night), icon(R.drawable.otzr_ic_moon, 24), on = settings.night) {
            // with a theme this screen keeps its colours, so the balls stay to show that the night is on
            settings.night = !settings.night
            again = activity.javaClass
            ReaderApp.applyTheme(settings)
        }
        lookItem { activity.recreate() }
    }

    /** "ערכת נושא": a small ball in each theme's colours, with its name. */
    private fun lookItem(rebuild: () -> Unit) {
        val settings = activity.app.settings
        val looks = listOf<Pair<String, Look?>>(Looks.DEFAULT to null) + Looks.all.map { it.id to it }
        val options = choices(looks.size, 62) { i ->
            val (id, look) = looks[i]
            val on = settings.look == id
            val words = activity.getString(look?.name ?: R.string.look_default)
            ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                tag = "look_$id"; contentDescription = words; isSelected = on; isClickable = true; isFocusable = true
                val dot = View(activity).apply {
                    background = Panel(look?.header ?: Grad.plain(0xFF342C69.toInt()), radii = FloatArray(4) { ui.dp(21f).toFloat() })
                    elevation = ui.dp(4f).toFloat(); outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    clipToOutline = true
                }
                val ring = FrameLayout(activity).apply {
                    if (on) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(ui.dp(3), ui.colors.button) }
                    setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
                    addView(dot, LayoutParams(ui.dp(42), ui.dp(42)))
                }
                addView(ring, LinearLayout.LayoutParams(-2, -2))
                addView(air(words, 12f, on).apply { gravity = Gravity.CENTER; maxLines = 2; setPadding(0, ui.dp(3), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
                setOnClickListener {
                    if (on) return@setOnClickListener
                    settings.look = id
                    again = activity.javaClass
                    rebuild()
                }
            }
        }
        item("view_look", activity.getString(R.string.look_title), icon(R.drawable.ic_look, 24), options = options)
    }

    private var refused: () -> Unit = {}
    private lateinit var percent: TextView
    private lateinit var minus: View
    private lateinit var plus: View
    private var wanted = 1f

    /** What belongs to studying: the day's topics and the column (in a booklet), the distance and the background colour. */
    private fun fillStudy(topics: (() -> Unit)?, zoom: Zoom, fit: Fit?, choose: (PageMode) -> Unit) {
        if (topics != null) item("study_topics", activity.getString(R.string.today_topics), icon(R.drawable.ic_list, 24)) { close(); topics() }
        // the column: at once, no choices under it
        // never greyed out (owner, 2026-12-25): where the study's columns and size are not known, a bubble says so
        if (fit != null) item("column_fit", activity.getString(R.string.column_fit), icon(R.drawable.ic_column, 24), on = fit.on) {
            close(); if (fit.can) fit.tap() else refused()
        }
        // the distance: a small ball of minus and one of plus, the size between them; it stays open while they are tapped
        val size = ui.row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; gravity = Gravity.CENTER_VERTICAL }
        fun sign(text: String, words: Int, up: Boolean) = ball(40, false, ui.label(text, 24f, Color.WHITE, true)).apply {
            contentDescription = activity.getString(words); isClickable = true; isFocusable = true
            tag = if (up) "zoom_in" else "zoom_out"
            setOnClickListener { wanted = ZoomSteps.next(wanted, up, zoom.max); zoom.to(wanted); showSize(zoom) }
        }
        minus = sign("−", R.string.zoom_out, false); plus = sign("+", R.string.zoom_in, true)
        percent = air("", 18f).apply { gravity = Gravity.CENTER; tag = "zoom_percent"; textDirection = View.TEXT_DIRECTION_LTR }
        size.addView(minus)
        size.addView(percent, LinearLayout.LayoutParams(ui.dp(70), -2))
        size.addView(plus)
        item("ball_size", activity.getString(R.string.view_distance), icon(R.drawable.ic_zoom_in, 26), options = size)

        // the background colour: the six papers
        val names = mapOf(PageMode.WHITE to R.string.mode_white, PageMode.CREAM to R.string.mode_cream, PageMode.SEPIA to R.string.mode_sepia,
            PageMode.GREEN to R.string.mode_green, PageMode.GRAY to R.string.mode_gray, PageMode.NIGHT to R.string.mode_night)
        val painters = mutableListOf<() -> Unit>()
        val modes = PageMode.entries
        val chosen = activity.app.settings.readingMode
        val letter = ui.label(activity.getString(R.string.mode_letter), 16f, chosen.ink, true).apply {
            gravity = Gravity.CENTER
            background = Ring(chosen.paper, 0, ui.dp(1).toFloat(), small = true)
            layoutParams = LayoutParams(ui.dp(26), ui.dp(26))
        }
        val papers = choices(modes.size, 60) { i ->
            val mode = modes[i]
            val words = activity.getString(names.getValue(mode))
            val circle = ui.label(activity.getString(R.string.mode_letter), 20f, mode.ink, true).apply { gravity = Gravity.CENTER }
            val name = air(words, 13f, false).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, ui.dp(4), 0, 0) }
            val cell = ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                tag = "mode_" + mode.key; contentDescription = words; isClickable = true; isFocusable = true
                addView(circle, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
                addView(name, LinearLayout.LayoutParams(-1, -2))
                setOnClickListener { choose(mode); painters.forEach { it() } }
            }
            val paint = {
                val on = activity.app.settings.readingMode == mode
                // the chosen one has a white ring round it, with a gap
                circle.background = Ring(mode.paper, if (on) ui.colors.button else 0, ui.dp(1).toFloat())
                name.typeface = if (on) ui.medium else ui.font
                cell.isSelected = on
            }
            paint(); painters += paint
            cell
        }
        painters += { val now = activity.app.settings.readingMode; letter.setTextColor(now.ink); letter.background = Ring(now.paper, 0, ui.dp(1).toFloat(), small = true) }
        item("ball_mode", activity.getString(R.string.view_background), letter, options = papers)

        wanted = zoom.now
        showSize(zoom)
    }

    private fun showSize(zoom: Zoom) {
        percent.text = "${ZoomSteps.percent(wanted)}%"
        for ((view, can) in listOf(minus to (wanted > 1.001f), plus to (wanted < zoom.max - .001f))) { view.isEnabled = can; view.alpha = if (can) 1f else .4f }
    }

    /** A flat circle in the theme's colour (owner, 2026-12-25); [ring]: a white ring inside its edge, while chosen or open. */
    private class Ball(private val u: Float, var ring: Boolean, private val color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val b = bounds; val r = minOf(b.width(), b.height()) / 2f
            paint.style = Paint.Style.FILL; paint.color = color
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, paint)
            if (ring) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * u; paint.color = 0xF2FFFFFF.toInt()
                canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r - 4f * u, paint)
            }
        }
        override fun getOutline(outline: android.graphics.Outline) = outline.setOval(bounds)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** A circle of paper; when chosen, smaller inside a ring. */
    private class Ring(private val paper: Int, private val ring: Int, private val unit: Float, private val small: Boolean = false) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val x = bounds.exactCenterX(); val y = bounds.exactCenterY(); val r = if (small) minOf(bounds.width(), bounds.height()) / 2f - unit else 23 * unit
            paint.style = Paint.Style.FILL; paint.color = paper
            canvas.drawCircle(x, y, r, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = if (small) 1.5f * unit else unit; paint.color = if (small) Color.WHITE else 0xFFBDB7CF.toInt()
            canvas.drawCircle(x, y, r - unit / 2, paint)
            if (ring != 0) { paint.strokeWidth = 3 * unit; paint.color = ring; canvas.drawCircle(x, y, 26.4f * unit, paint) }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val BALL = 48
        private val INK = 0xFF252438.toInt()
        /** A choice rebuilt this screen: the balls open again on it, so the reader goes on from where he was. */
        private var again: Class<out Activity>? = null
        private var againStudy = false

        fun forApp(activity: Activity, ui: Ui, arrow: View) = ViewPanel(activity, ui, arrow) {}.apply { fillApp(); open() }

        /** The arrow of the reading screen: the themes, at once. */
        fun forReader(activity: Activity, ui: Ui, arrow: View, closed: () -> Unit, rebuild: () -> Unit) =
            ViewPanel(activity, ui, arrow, closed = closed).apply {
                lookItem(rebuild); items.first().getChildAt(0).performClick(); open()
            }

        /** The target button of the reading screen. [topics] null: a file that is no booklet. */
        fun forStudy(activity: Activity, ui: Ui, button: View, right: Boolean, topics: (() -> Unit)?, zoom: Zoom, fit: Fit?, closed: () -> Unit,
                     refused: () -> Unit, choose: (PageMode) -> Unit) =
            ViewPanel(activity, ui, button, rising = true, atRight = right, closed = closed).apply { this.refused = refused; fillStudy(topics, zoom, fit, choose); open() }

        fun keepStudyOpen(activity: Activity) { again = activity.javaClass; againStudy = true }

        /** Whether the balls were open when this screen was built anew; asked once. */
        fun wasOpen(activity: Activity): Boolean = (again == activity.javaClass && !againStudy).also { if (it) again = null }
        fun studyWasOpen(activity: Activity): Boolean = (again == activity.javaClass && againStudy).also { if (it) { again = null; againStudy = false } }
    }
}

/** "ערכת נושא": every theme by its name, with a small picture of the list in it (owner, 2026-12-24). */
object LookChooser {
    /** The open window (for tests). */
    var last: Dialog? = null
        private set

    fun show(activity: Activity, ui: Ui): Dialog {
        val dialog = Dialog(activity)
        val group = Messages.group(ui).apply { setPadding(ui.dp(10), ui.dp(14), ui.dp(10), ui.dp(10)) }
        group.addView(ui.label(activity.getString(R.string.look_title), 21f, ui.colors.ink, true).apply {
            typeface = ui.heading; setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(10)); textDirection = View.TEXT_DIRECTION_LOCALE
        })
        val list = ui.column()
        fun row(id: String, name: Int, look: Look?) = list.addView(ui.row().apply {
            val on = activity.app.settings.look == id
            tag = "look_$id"; contentDescription = activity.getString(name); isSelected = on
            minimumHeight = ui.dp(66); isClickable = true; isFocusable = true
            setPadding(ui.dp(10), 0, ui.dp(14), 0)
            background = RippleDrawable(ColorStateList.valueOf(0x22888888), if (on) ui.rounded(ui.colors.selection, 16f) else null, ui.rounded(-1, 16f))
            addView(RadioButton(activity).apply {
                isChecked = on; isClickable = false; isFocusable = false
                buttonTintList = ColorStateList.valueOf(if (on) ui.colors.accent else ui.colors.muted)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(42)))
            addView(ui.label(activity.getString(name), 17f, ui.colors.ink, on), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Preview(activity, ui, look), LinearLayout.LayoutParams(ui.dp(76), ui.dp(50)))
            setOnClickListener {
                dialog.dismiss()
                if (!on) { activity.app.settings.look = id; activity.recreate() }
            }
        }, LinearLayout.LayoutParams(-1, -2))
        row(Looks.DEFAULT, R.string.look_default, null)
        list.addView(ui.label(activity.getString(R.string.look_blacks), 14f, ui.colors.accent, true).apply { setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(4)) })
        Looks.all.filter { it.black }.forEach { row(it.id, it.name, it) }
        list.addView(View(activity).apply { setBackgroundColor(ui.colors.border) }, LinearLayout.LayoutParams(-1, ui.dp(1)).apply { setMargins(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8)) })
        Looks.all.filter { !it.black }.forEach { row(it.id, it.name, it) }
        val scroll = ScrollView(activity).apply { addView(list); tag = "look_list"; isScrollbarFadingEnabled = false }
        group.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val sheet = Messages.sheet(ui)
        sheet.addView(group, LinearLayout.LayoutParams(-1, 0, 1f))
        sheet.addView(Messages.cancel(ui, activity.getString(R.string.action_close)) { dialog.dismiss() }.apply { tag = "look_close" }, Messages.gap(ui))
        Messages.show(dialog, sheet, ui, cancelable = true)
        // the whole list if it fits, and never over the top bar
        val tall = (activity.resources.displayMetrics.heightPixels * .8f).toInt()
        dialog.window?.setLayout(dialog.window!!.attributes.width, minOf(tall, ui.dp(66 * 9 + 170)))
        last = dialog
        return dialog
    }

    fun preview(context: Context, ui: Ui, look: Look?): View = Preview(context, ui, look)

    /** The list in small: the top bar, two files and the round button, in the theme's own gradients. */
    private class Preview(context: Context, private val ui: Ui, look: Look?) : View(context) {
        private fun plain(color: String) = Grad("180deg, $color 0%, $color 100%")
        private val u = ui.dp(1).toFloat()
        private val r = FloatArray(4) { 10 * u }
        private val back = Panel(look?.canvas ?: plain("#F1F0F8"), halo = look?.halo, radii = r)
        private val rim = look?.rim ?: plain("#CFC9E2")
        private val top = Panel(look?.header ?: plain("#342C69"), rim, u, floatArrayOf(10 * u, 10 * u, 3 * u, 3 * u), rimBelowOnly = true)
        private val cards = List(2) { Panel(look?.card ?: plain("#FFFFFF"), rim, u, FloatArray(4) { 3 * u }) }
        private val button = Panel(look?.button ?: plain("#57479F"), radii = FloatArray(4) { 7 * u })

        init {
            background = GradientDrawable().apply { cornerRadius = 10 * u; setColor(Color.TRANSPARENT) }
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, 10 * u)
            }
            elevation = 2 * u
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            fun at(l: Float, t: Float, r: Float, b: Float) = Rect(l.toInt(), t.toInt(), r.toInt(), b.toInt())
            back.bounds = at(0f, 0f, w.toFloat(), h.toFloat())
            top.bounds = at(0f, 0f, w.toFloat(), 13 * u)
            cards.forEachIndexed { i, c -> val y = 18 * u + i * 13 * u; c.bounds = at(7 * u, y, w - 7 * u, y + 10 * u) }
            button.bounds = at(5 * u, h - 17 * u, 18 * u, h - 4 * u)
        }

        override fun onDraw(canvas: Canvas) { back.draw(canvas); top.draw(canvas); cards.forEach { it.draw(canvas) }; button.draw(canvas) }
    }
}

/**
 * "בחר מראה" (owner, 2026-12-25): the first time the app is opened, every theme with its small picture, so the reader
 * learns there are themes before he ever opens the arrow. Its words are the owner's approved ones.
 */
object FirstLook {
    /** The open window (for tests). */
    var last: Dialog? = null
        private set
    /** A theme was chosen and the list is built anew: it asks for all files once it is back. */
    var askNext = false

    /** [then]: after "המשך", when the list stays as it is. */
    fun show(activity: Activity, then: () -> Unit): Dialog {
        val settings = activity.app.settings
        val before = settings.look
        val dialog = Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar_Fullscreen)
        fun build(): View {
            // the screen itself in the theme tapped, at once, to see how it looks (owner, 2026-12-25)
            val ui = Ui(activity)
            val root = ui.column().apply { background = ui.canvasBack(); tag = "first_look" }
            root.addView(ui.column().apply {
                background = ui.rounded(ui.colors.header, 26f, bottomOnly = true)
                setPadding(ui.dp(24), ui.dp(40), ui.dp(24), ui.dp(20))
                addView(ui.label(activity.getString(R.string.first_look_title), 28f, ui.headerInk, true).apply { typeface = ui.heading; textDirection = View.TEXT_DIRECTION_LOCALE })
                addView(ui.label(activity.getString(R.string.first_look_hint), 15f, (ui.headerInk and 0xFFFFFF) or 0xD9000000.toInt()).apply {
                    setPadding(0, ui.dp(6), 0, 0); textDirection = View.TEXT_DIRECTION_LOCALE
                })
            }, LinearLayout.LayoutParams(-1, -2))
            val list = ui.column().apply { setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(8)) }
            fun row(id: String, name: Int, look: Look?) {
                val on = settings.look == id
                list.addView(ui.row().apply {
                    tag = "first_look_$id"; contentDescription = activity.getString(name); isSelected = on
                    minimumHeight = ui.dp(58); isClickable = true; isFocusable = true
                    setPadding(ui.dp(10), 0, ui.dp(14), 0)
                    background = if (on) ui.rounded(ui.colors.selection, 16f) else null
                    addView(RadioButton(activity).apply {
                        isChecked = on; isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        buttonTintList = ColorStateList.valueOf(if (on) ui.colors.accent else ui.colors.muted)
                    }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(42)))
                    addView(ui.label(activity.getString(name), 17f, if (on) ui.colors.ink else ui.onCanvas, on), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LookChooser.preview(activity, ui, look), LinearLayout.LayoutParams(ui.dp(76), ui.dp(50)))
                    setOnClickListener {
                        if (on) return@setOnClickListener
                        settings.look = id
                        val y = (dialog.window?.decorView?.findViewWithTag<ScrollView>("first_look_list"))?.scrollY ?: 0
                        dialog.setContentView(build())
                        dialog.window?.decorView?.findViewWithTag<ScrollView>("first_look_list")?.let { s -> s.post { s.scrollTo(0, y) } }
                    }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(2) })
            }
            row(Looks.DEFAULT, R.string.look_default, null)
            list.addView(ui.label(activity.getString(R.string.look_blacks), 14f, ui.onCanvasAccent, true).apply { setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(4)) })
            Looks.all.filter { it.black }.forEach { row(it.id, it.name, it) }
            list.addView(View(activity).apply { setBackgroundColor(ui.colors.border) }, LinearLayout.LayoutParams(-1, ui.dp(1)).apply { setMargins(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6)) })
            Looks.all.filter { !it.black }.forEach { row(it.id, it.name, it) }
            root.addView(ScrollView(activity).apply { tag = "first_look_list"; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(ui.label(activity.getString(R.string.first_look_go), 18f, ui.colors.buttonInk, true).apply {
                tag = "first_look_go"; gravity = Gravity.CENTER; isClickable = true; isFocusable = true
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), ui.rounded(ui.colors.button, 28f), null)
                elevation = ui.dp(5).toFloat()
                setOnClickListener {
                    settings.lookAsked = true
                    dialog.dismiss()
                    if (settings.look != before) { askNext = true; activity.recreate() } else then()
                }
            }, LinearLayout.LayoutParams(-1, ui.dp(56)).apply { setMargins(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(24)) })
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                v.setPadding(bars.left, 0, bars.right, bars.bottom); insets
            }
            return root
        }
        dialog.setContentView(build())
        dialog.setCancelable(false)
        dialog.show()
        last = dialog
        return dialog
    }
}
