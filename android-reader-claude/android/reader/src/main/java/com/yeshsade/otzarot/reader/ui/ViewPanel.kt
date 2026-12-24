// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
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
 * What the arrow in the top bar opens (owner, 2026-12-24: "במקום הירח יהיה חץ ללמטה. לחיצה פותחת אפשרויות"): a small
 * panel right under it. While reading: the six page modes, and the magnifiers with the size between them; it stays
 * open while they are tapped. On the other screens: night, and the theme. A touch beside it only closes it.
 */
@SuppressLint("ViewConstructor", "RtlHardcoded")
class ViewPanel private constructor(private val activity: Activity, private val ui: Ui, private val arrow: View,
                                    private val closed: () -> Unit) : FrameLayout(activity) {
    /** "טור": one column on the whole screen, and back to the whole page. [can] false: this study's size is not known yet. */
    class Fit(val on: Boolean, val can: Boolean, val tap: () -> Unit)
    /** The page's size on the reading screen. */
    interface Zoom { val now: Float; val max: Float; fun to(zoom: Float) }

    private val box = ui.column().apply {
        tag = "view_panel"
        background = ui.rounded(ui.colors.card, 24f, border = if (ui.night) ui.colors.border else null)
        elevation = ui.dp(12).toFloat()
        isClickable = true
        setPadding(ui.dp(12), ui.dp(18), ui.dp(12), ui.dp(16))
    }

    private fun open() {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val at = IntArray(2); arrow.getLocationInWindow(at)
        // the top bar may still be sliding in: the panel belongs where the arrow will rest
        var up: View? = arrow
        while (up != null) { at[1] -= up.translationY.toInt(); up = up.parent as? View }
        val home = IntArray(2); content.getLocationInWindow(home)
        addView(box, LayoutParams(box.layoutParams?.width ?: -2, -2, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = ui.dp(12); topMargin = at[1] - home[1] + arrow.height + ui.dp(12)
        })
        // above everything on the screen, whatever its height
        elevation = ui.dp(20).toFloat(); outlineProvider = null
        content.addView(this, LayoutParams(-1, -1))
        arrow.animate().rotation(180f).setDuration(160).start()
        box.pivotX = ui.dp(60).toFloat(); box.pivotY = 0f
        box.scaleX = .7f; box.scaleY = .3f; box.alpha = 0f
        box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    fun close() {
        if (parent == null || !open) return
        open = false
        arrow.animate().rotation(0f).setDuration(160).start()
        box.animate().scaleX(.7f).scaleY(.3f).alpha(0f).setDuration(130).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
        closed()
    }
    var open = true
        private set

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
        return true
    }

    private fun icon(resource: Int, words: String, on: Boolean, name: String, action: () -> Unit) = ui.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        tag = name
        contentDescription = words; isSelected = on; isClickable = true; isFocusable = true
        addView(ImageView(activity).apply {
            setImageResource(resource)
            imageTintList = ColorStateList.valueOf(if (on) ui.onAccent else ui.colors.accent)
            background = ui.rounded(if (on) ui.colors.accent else ui.colors.selection, 20f)
            setPadding(ui.dp(17), ui.dp(17), ui.dp(17), ui.dp(17))
        }, LinearLayout.LayoutParams(ui.dp(62), ui.dp(62)))
        addView(ui.label(words, 16f, ui.colors.ink, true).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(8), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        setOnClickListener { action() }
    }

    /** The list, the settings: night, and the theme. */
    private fun fillApp() {
        val settings = activity.app.settings
        val line = ui.row().apply { gravity = Gravity.TOP }
        line.addView(icon(R.drawable.otzr_ic_moon, activity.getString(R.string.view_night), settings.night, "view_night") {
            // with a theme this screen keeps its colours, so the panel stays to show that the night is on
            settings.night = !settings.night
            again = activity.javaClass
            ReaderApp.applyTheme(settings)
        }, LinearLayout.LayoutParams(ui.dp(88), -2))
        line.addView(icon(R.drawable.ic_look, activity.getString(R.string.look_title), false, "view_look") {
            close(); LookChooser.show(activity, ui)
        }, LinearLayout.LayoutParams(ui.dp(100), -2))
        box.addView(line)
    }

    private lateinit var percent: TextView
    private lateinit var minus: View
    private lateinit var plus: View
    private var wanted = 1f

    /** The reading screen: the page modes, and under them the size. */
    private fun fillReader(zoom: Zoom, fit: Fit?, choose: (PageMode) -> Unit) {
        val names = mapOf(PageMode.WHITE to R.string.mode_white, PageMode.CREAM to R.string.mode_cream, PageMode.SEPIA to R.string.mode_sepia,
            PageMode.GREEN to R.string.mode_green, PageMode.GRAY to R.string.mode_gray, PageMode.NIGHT to R.string.mode_night)
        // six in a row where there is room for them; on a narrow phone two rows of three
        val screen = activity.resources.configuration.screenWidthDp
        val oneRow = screen >= 6 * 60 + 24 + 24
        val cell = if (oneRow) 60 else minOf(92, (screen - 48) / 3)
        (box.layoutParams ?: LayoutParams(-2, -2)).let { it.width = ui.dp((if (oneRow) 6 else 3) * cell + 24); box.layoutParams = it }
        val painters = mutableListOf<() -> Unit>()
        PageMode.entries.chunked(if (oneRow) 6 else 3).forEachIndexed { n, some ->
            val line = ui.row().apply { gravity = Gravity.TOP; if (n > 0) setPadding(0, ui.dp(16), 0, 0) }
            for (mode in some) {
                val words = activity.getString(names.getValue(mode))
                val circle = ui.label(activity.getString(R.string.mode_letter), 20f, mode.ink, true).apply { gravity = Gravity.CENTER }
                val name = ui.label(words, 13f, ui.colors.ink).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, ui.dp(4), 0, 0) }
                val item = ui.column().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    tag = "mode_" + mode.key; contentDescription = words; isClickable = true; isFocusable = true
                    addView(circle, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
                    addView(name, LinearLayout.LayoutParams(-1, -2))
                    setOnClickListener { choose(mode); painters.forEach { it() } }
                }
                val paint = {
                    val on = activity.app.settings.readingMode == mode
                    // the chosen one has a ring round it, with a gap
                    circle.background = Ring(mode.paper, if (on) ui.colors.accent else 0, ui.dp(1).toFloat())
                    name.typeface = if (on) ui.medium else ui.font
                    item.isSelected = on
                }
                paint(); painters += paint
                line.addView(item, LinearLayout.LayoutParams(ui.dp(cell), -2))
            }
            box.addView(line)
        }
        box.addView(View(activity).apply { setBackgroundColor(ui.colors.border) }, LinearLayout.LayoutParams(-1, ui.dp(1)).apply { setMargins(ui.dp(4), ui.dp(16), ui.dp(4), ui.dp(14)) })
        val line = ui.row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; gravity = Gravity.CENTER }
        fun magnifier(resource: Int, words: Int, up: Boolean) = ImageView(activity).apply {
            setImageResource(resource)
            imageTintList = ColorStateList.valueOf(ui.colors.accent)
            background = RippleDrawable(ColorStateList.valueOf(0x33888888), ui.rounded(ui.colors.selection, 18f), null)
            setPadding(ui.dp(17), ui.dp(13), ui.dp(17), ui.dp(13))
            contentDescription = activity.getString(words); isClickable = true; isFocusable = true
            tag = if (up) "zoom_in" else "zoom_out"
            setOnClickListener { wanted = ZoomSteps.next(wanted, up, zoom.max); zoom.to(wanted); showSize(zoom) }
        }
        minus = magnifier(R.drawable.ic_zoom_out, R.string.zoom_out, false); plus = magnifier(R.drawable.ic_zoom_in, R.string.zoom_in, true)
        percent = ui.label("", 20f, ui.colors.ink, true).apply { gravity = Gravity.CENTER; tag = "zoom_percent"; textDirection = View.TEXT_DIRECTION_LTR }
        line.addView(minus, LinearLayout.LayoutParams(ui.dp(62), ui.dp(54)))
        line.addView(percent, LinearLayout.LayoutParams(ui.dp(112), -2))
        line.addView(plus, LinearLayout.LayoutParams(ui.dp(62), ui.dp(54)))
        box.addView(line, LinearLayout.LayoutParams(-1, -2))
        if (fit != null) box.addView(ui.row().apply {
            gravity = Gravity.CENTER; minimumHeight = ui.dp(54)
            tag = "column_fit"; contentDescription = activity.getString(R.string.column_fit); isSelected = fit.on
            isClickable = true; isFocusable = true; isEnabled = fit.can; alpha = if (fit.can) 1f else .4f
            val ink = if (fit.on) ui.colors.buttonInk else ui.colors.accent
            background = RippleDrawable(ColorStateList.valueOf(0x33888888), ui.rounded(if (fit.on) ui.colors.button else ui.colors.selection, 18f), null)
            addView(ImageView(activity).apply { setImageResource(R.drawable.ic_column); imageTintList = ColorStateList.valueOf(ink) }, LinearLayout.LayoutParams(ui.dp(26), ui.dp(26)).apply { marginEnd = ui.dp(10) })
            addView(ui.label(activity.getString(R.string.column_fit), 17f, ink, true))
            setOnClickListener { close(); fit.tap() }
        }, LinearLayout.LayoutParams(-1, ui.dp(54)).apply { setMargins(ui.dp(4), ui.dp(12), ui.dp(4), 0) })
        wanted = zoom.now
        showSize(zoom)
    }

    private fun showSize(zoom: Zoom) {
        percent.text = "${ZoomSteps.percent(wanted)}%"
        for ((view, can) in listOf(minus to (wanted > 1.001f), plus to (wanted < zoom.max - .001f))) { view.isEnabled = can; view.alpha = if (can) 1f else .4f }
    }

    /** A circle of paper; when chosen, smaller inside a ring. */
    private class Ring(private val paper: Int, private val ring: Int, private val unit: Float) : Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val x = bounds.exactCenterX(); val y = bounds.exactCenterY(); val r = 23 * unit
            paint.style = android.graphics.Paint.Style.FILL; paint.color = paper
            canvas.drawCircle(x, y, r, paint)
            paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = unit; paint.color = 0xFFBDB7CF.toInt()
            canvas.drawCircle(x, y, r - unit / 2, paint)
            if (ring != 0) { paint.strokeWidth = 3 * unit; paint.color = ring; canvas.drawCircle(x, y, 26.4f * unit, paint) }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    companion object {
        /** A choice rebuilt this screen: the panel opens again on it, so the reader goes on from where he was. */
        private var again: Class<out Activity>? = null

        fun forApp(activity: Activity, ui: Ui, arrow: View) = ViewPanel(activity, ui, arrow) {}.apply { fillApp(); open() }

        fun forReader(activity: Activity, ui: Ui, arrow: View, zoom: Zoom, fit: Fit?, closed: () -> Unit, choose: (PageMode) -> Unit) =
            ViewPanel(activity, ui, arrow, closed).apply { fillReader(zoom, fit, choose); open() }

        fun keepOpen(activity: Activity) { again = activity.javaClass }

        /** Whether the panel was open when this screen was built anew; asked once. */
        fun wasOpen(activity: Activity): Boolean = (again == activity.javaClass).also { if (it) again = null }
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
