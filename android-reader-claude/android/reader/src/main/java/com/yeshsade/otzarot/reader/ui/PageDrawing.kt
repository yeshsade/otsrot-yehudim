// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/**
 * The boxes of a topic inside a small drawing of its page (owner, 2026-12-24, after his own sketch: the numbers "טור 1…"
 * were not understood). Each column stands for a column of the page, with straight lines for its text and its boxes in
 * the outer margin, where they are printed; a part that was learned turns lilac, and the whole part can be tapped.
 * Two upright pages are an open book; a page printed lying down is one wide low sheet.
 */
object PageDrawing {
    /** One part of a column. */
    class Part(val checked: Boolean, val words: String, val tap: (PartView) -> Unit)
    /** A page: its name, and its columns from the right; a column may have fewer parts, or none. */
    class Page(val name: String, val columns: List<List<Part>>)

    private class Ink(val paper: Int, val strip: Int, val stripInk: Int, val cover: Int, val fold: Int, val foldMid: Int,
                      val line: Int, val lineOn: Int, val partOn: Int, val box: Int, val tick: Int, val edge: Int)

    private fun ink(ui: Ui): Ink {
        val c = ui.colors
        if (ui.look == null && !ui.night) return Ink(Color.WHITE, 0xFFE4DCF9.toInt(), 0xFF342C69.toInt(), c.accent, 0xFFCFC6EA.toInt(), 0xFFF3F0FB.toInt(),
            0xFFD3CEE3.toInt(), 0xFFA99BDD.toInt(), 0xFFEBE5FB.toInt(), c.accent, Color.WHITE, 0xFF8F86B5.toInt())
        val paper = if (ui.night) Looks.mix(c.card, Color.WHITE, .07f) else Color.WHITE
        val strong = if (ui.look == null) c.accent else c.button
        return Ink(paper, Looks.mix(paper, c.accent, .2f), c.ink, if (ui.night) Looks.mix(strong, Color.BLACK, .35f) else strong,
            Looks.mix(paper, if (ui.night) Color.BLACK else c.accent, if (ui.night) .5f else .3f), Looks.mix(paper, if (ui.night) Color.BLACK else c.accent, .08f),
            Looks.mix(paper, c.muted, .3f), Looks.mix(paper, c.accent, .6f), Looks.mix(paper, c.accent, .16f), c.accent, Looks.inkOver(c.accent), Looks.mix(paper, c.accent, .5f))
    }

    /** Two facing pages, the first on the right. */
    fun book(context: Context, ui: Ui, right: Page, left: Page): View {
        val ink = ink(ui)
        return ui.row().apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            isBaselineAligned = false; gravity = Gravity.TOP
            background = ui.plain(ink.cover, 16f)
            float(this, ui, 5)
            setPadding(ui.dp(7), ui.dp(7), ui.dp(7), ui.dp(10))
            addView(sheet(context, ui, ink, right, PART, fold = 1), LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = ui.dp(2) })
            addView(sheet(context, ui, ink, left, PART, fold = -1), LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    /** One upright page by itself. */
    fun upright(context: Context, ui: Ui, page: Page): View = ui.row().apply {
        gravity = Gravity.CENTER
        clipChildren = false; clipToPadding = false
        addView(sheet(context, ui, ink(ui), page, PART, fold = 0), LinearLayout.LayoutParams(ui.dp(190), -2))
    }

    /** One page printed lying down: wide and low, over the whole card. */
    fun lying(context: Context, ui: Ui, page: Page): View = sheet(context, ui, ink(ui), page, PART_LOW, fold = 0)

    /** [fold]: 1 — the right page of a book, -1 — the left one, 0 — a sheet by itself. */
    private fun sheet(context: Context, ui: Ui, ink: Ink, page: Page, part: Int, fold: Int): View {
        val soft = 12f; val sharp = 4f
        // clockwise from the top left
        val r = when (fold) { 1 -> listOf(sharp, soft, soft, sharp); -1 -> listOf(soft, sharp, sharp, soft); else -> List(4) { 6f } }.map { ui.dp(it).toFloat() }
        val edge = if (fold == 0) ui.dp(1.5f) else 0
        return ui.column().apply {
            tag = "page_drawing"
            background = Paper(ink, fold, r, edge.toFloat())
            setPadding(edge, edge, edge, edge)
            if (fold == 0) float(this, ui, 4)
            addView(ui.label(page.name, 15f, ink.stripInk, true).apply {
                gravity = Gravity.CENTER; minimumHeight = ui.dp(32); maxLines = 1
                background = GradientDrawable().apply {
                    setColor(ink.strip)
                    val a = (r[0] - edge).coerceAtLeast(0f); val b = (r[1] - edge).coerceAtLeast(0f)
                    cornerRadii = floatArrayOf(a, a, b, b, 0f, 0f, 0f, 0f)
                }
            }, LinearLayout.LayoutParams(-1, -2))
            val most = page.columns.maxOf { it.size }.coerceAtLeast(1)
            addView(ui.row().apply {
                // the first column is the rightmost, as printed, whatever the app's language
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.TOP; isBaselineAligned = false
                setPadding(ui.dp(4), ui.dp(9), ui.dp(4), ui.dp(9))
                page.columns.forEachIndexed { i, parts ->
                    // the middle of a lying page is wider: there is the fold of the paper
                    val gap = if (i == 0) 0 else if (page.columns.size > 2 && i == page.columns.size / 2) 18 else 7
                    addView(ui.column().apply {
                        minimumHeight = ui.dp(part) * most
                        parts.forEachIndexed { n, p ->
                            val place = if (parts.size == 1 || n == 0) 0f else if (n == parts.lastIndex) 1f else .5f
                            addView(PartView(context, ui, ink.let { intArrayOf(it.line, it.lineOn, it.partOn, it.box, it.tick, it.paper) }, p,
                                boxRight = i % 2 == 0, place = place, lines = if (part > 70) 5 else 4), LinearLayout.LayoutParams(-1, ui.dp(part)))
                        }
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(gap) })
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun float(view: View, ui: Ui, height: Int) {
        view.elevation = ui.dp(height).toFloat()
        if (Build.VERSION.SDK_INT >= 28) { val s = ui.look?.shadow ?: 0xFF3C2D78.toInt(); view.outlineSpotShadowColor = s; view.outlineAmbientShadowColor = s }
    }

    /** The paper: plain, or darker towards the fold of the book; a sheet by itself has a thin edge. */
    private class Paper(private val ink: Ink, private val fold: Int, private val r: List<Float>, private val edge: Float) : android.graphics.drawable.Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shape = Path()
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink.edge }
        private val inner = Path()
        override fun onBoundsChange(b: android.graphics.Rect) {
            fun path(p: Path, less: Float) { p.reset(); p.addRoundRect(RectF(b).apply { inset(less, less) }, FloatArray(8) { (r[it / 2] - less).coerceAtLeast(0f) }, Path.Direction.CW) }
            path(shape, 0f); path(inner, edge)
            paint.color = ink.paper
            if (fold != 0) {
                val from = (if (fold == 1) b.left else b.right).toFloat(); val to = (if (fold == 1) b.right else b.left).toFloat()
                paint.shader = LinearGradient(from, 0f, to, 0f, intArrayOf(ink.fold, ink.foldMid, ink.paper, ink.paper), floatArrayOf(0f, .09f, .2f, 1f), Shader.TileMode.CLAMP)
            }
        }
        override fun draw(canvas: Canvas) { if (edge > 0) canvas.drawPath(shape, line); canvas.drawPath(if (edge > 0) inner else shape, paint) }
        override fun getOutline(outline: android.graphics.Outline) { outline.setRoundRect(bounds, r.max()) }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** A part of a column: its lines of text, its box in the outer margin, and all of it answers a tap. */
    @SuppressLint("ViewConstructor")
    class PartView(context: Context, private val ui: Ui, private val ink: IntArray, private val part: Part,
                   private val boxRight: Boolean, private val place: Float, private val lines: Int) : View(context) {
        var checked = part.checked
            set(v) { field = v; describe(); invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val tick = Path()
        init {
            tag = "progress_box"; isClickable = true; isFocusable = true
            describe()
            setOnClickListener { part.tap(this) }
        }
        private fun describe() { contentDescription = part.words + if (checked) " ✓" else "" }

        override fun onDraw(canvas: Canvas) {
            val u = ui.dp(1f).toFloat(); val w = width.toFloat(); val h = height.toFloat()
            paint.style = Paint.Style.FILL
            if (checked) { paint.color = ink[2]; canvas.drawRoundRect(0f, u, w, h - u, 7 * u, 7 * u, paint) }
            val side = 23 * u; val pad = 3 * u
            // the text
            val from = if (boxRight) pad else pad + side + 5 * u
            val to = if (boxRight) w - pad - side - 5 * u else w - pad
            paint.color = if (checked) ink[1] else ink[0]
            val first = 9 * u; val last = h - 13 * u
            for (i in 0 until lines) {
                val y = first + (last - first) * i / (lines - 1)
                canvas.drawRoundRect(from, y, to, y + 4 * u, 2 * u, 2 * u, paint)
            }
            // the box
            val x = if (boxRight) w - pad - side else pad
            val y = 3 * u + (h - 6 * u - side) * place
            val r = 7 * u; val line = 2 * u
            paint.color = if (checked) ink[3] else ink[5]
            canvas.drawRoundRect(x, y, x + side, y + side, r, r, paint)
            paint.style = Paint.Style.STROKE
            if (checked) {
                paint.color = ink[4]; paint.strokeWidth = 2.4f * u
                tick.reset(); tick.moveTo(x + side * .27f, y + side * .52f); tick.lineTo(x + side * .44f, y + side * .68f); tick.lineTo(x + side * .74f, y + side * .35f)
                canvas.drawPath(tick, paint)
            } else {
                paint.color = ink[3]; paint.strokeWidth = line
                canvas.drawRoundRect(x + line / 2, y + line / 2, x + side - line / 2, y + side - line / 2, r - line / 2, r - line / 2, paint)
            }
        }
    }

    private const val PART = 78
    private const val PART_LOW = 56
}
