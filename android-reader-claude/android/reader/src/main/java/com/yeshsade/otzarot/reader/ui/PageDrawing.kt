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
    /**
     * A page: its name, and its columns from the right; a column may have fewer parts, or none. [study]: how much of the
     * page's height the study takes; under it is a commentary in smaller letters (owner, 2026-12-24: "פסים דקים יותר
     * לפירוש"). [vilna]: a page of gemara, the gemara in the middle and Rashi and Tosafot on its sides (2026-12-25).
     */
    class Page(val name: String, val columns: List<List<Part>>, val study: Float = 1f, val vilna: Boolean = false,
               /** Drawn as printed (owner, 2026-12-25): the page's size in points, each part where it is, the text of other days. */
               val width: Float = 0f, val height: Float = 0f, val placed: List<Placed> = emptyList(),
               val texts: List<RectF> = emptyList(), val commentary: RectF? = null)
    /** A part where it is printed, in points of the page; its box on the right or the left of it. */
    class Placed(val part: Part, val rect: RectF, val boxRight: Boolean)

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

    /** Two facing pages, the first on the right; each as tall as a real page for its width (owner, 2026-12-24). */
    fun book(context: Context, ui: Ui, right: Page, left: Page): View {
        val ink = ink(ui)
        return Capped(context, ui.dp(440)).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            isBaselineAligned = false; gravity = Gravity.TOP
            background = ui.plain(ink.cover, 16f)
            float(this, ui, 5)
            setPadding(ui.dp(7), ui.dp(7), ui.dp(7), ui.dp(10))
            addView(sheet(context, ui, ink, right, fold = 1, lying = false), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(2) })
            addView(sheet(context, ui, ink, left, fold = -1, lying = false), LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    /** One upright page by itself. */
    fun upright(context: Context, ui: Ui, page: Page): View = ui.row().apply {
        gravity = Gravity.CENTER
        clipChildren = false; clipToPadding = false
        addView(sheet(context, ui, ink(ui), page, fold = 0, lying = false), LinearLayout.LayoutParams(ui.dp(190), -2))
    }

    /** One page printed lying down: wide and low, as a real lying page, and never wider than the card. */
    fun lying(context: Context, ui: Ui, page: Page): View = Capped(context, ui.dp(520)).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false; clipToPadding = false
        addView(sheet(context, ui, ink(ui), page, fold = 0, lying = true), LinearLayout.LayoutParams(-1, -2))
    }

    /** As wide as it may be, up to [most]; its parent puts it in the middle. */
    private class Capped(context: Context, private val most: Int) : LinearLayout(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val w = minOf(View.MeasureSpec.getSize(widthSpec), most)
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), heightSpec)
        }
    }

    /** The page under its name: as tall as the printed page for its width (467.7 × 680.3 points, upright or lying). */
    private class Proportional(context: Context, var ratio: Float) : LinearLayout(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val w = View.MeasureSpec.getSize(widthSpec)
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((w * ratio).toInt(), View.MeasureSpec.EXACTLY))
        }
    }

    /** [fold]: 1 — the right page of a book, -1 — the left one, 0 — a sheet by itself. */
    private fun sheet(context: Context, ui: Ui, ink: Ink, page: Page, fold: Int, lying: Boolean): View {
        val soft = 12f; val sharp = 4f
        // clockwise from the top left
        val r = when (fold) { 1 -> listOf(sharp, soft, soft, sharp); -1 -> listOf(soft, sharp, sharp, soft); else -> List(4) { 6f } }.map { ui.dp(it).toFloat() }
        val edge = if (fold == 0) ui.dp(1.5f) else 0
        val colors = ink.let { intArrayOf(it.line, it.lineOn, it.partOn, it.box, it.tick, it.paper, it.edge) }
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
            val body = Proportional(context, if (lying) 467.7f / 680.3f * .92f else 680.3f / 467.7f * .92f).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(4), ui.dp(7), ui.dp(4), ui.dp(7))
            }
            if (page.placed.isNotEmpty() && page.width > 0f) {
                // as printed: a page of the real proportions, every part in its place
                (body as Proportional).ratio = page.height / page.width
                body.setPadding(0, 0, 0, 0)
                body.addView(Printed(context, ui, colors, page), LinearLayout.LayoutParams(-1, 0, 1f))
            } else if (page.vilna) {
                val p = page.columns.firstOrNull()?.firstOrNull()
                if (p != null) body.addView(PartView(context, ui, colors, p, boxRight = false, place = 1f, vilna = true), LinearLayout.LayoutParams(-1, 0, 1f))
            } else {
                val most = page.columns.maxOf { it.size }.coerceAtLeast(1)
                val study = page.study.coerceIn(.2f, 1f)
                body.addView(ui.row().apply {
                    // the first column is the rightmost, as printed, whatever the app's language
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    gravity = Gravity.TOP; isBaselineAligned = false
                    page.columns.forEachIndexed { i, parts ->
                        // the middle of a lying page is wider: there is the fold of the paper
                        val gap = if (i == 0) 0 else if (page.columns.size > 2 && i == page.columns.size / 2) 18 else 7
                        addView(ui.column().apply {
                            weightSum = most.toFloat()
                            parts.forEachIndexed { n, part ->
                                val place = if (parts.size == 1 || n == 0) 0f else if (n == parts.lastIndex) 1f else .5f
                                addView(PartView(context, ui, colors, part, boxRight = i % 2 == 0, place = place),
                                    LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = ui.dp(4) })
                            }
                        }, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = ui.dp(gap) })
                    }
                }, LinearLayout.LayoutParams(-1, 0, study))
                // the commentary under the study: thinner lines, not to be marked
                if (study < .85f) body.addView(Commentary(context, ui, ink.line, page.columns.size), LinearLayout.LayoutParams(-1, 0, 1f - study).apply { topMargin = ui.dp(5) })
            }
            addView(body, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /**
     * A page drawn as printed: pale lines where other text is (another day, another study), thin lines for the
     * commentary under the study, and the parts of today's study on top of them, each in its place.
     */
    @SuppressLint("ViewConstructor")
    private class Printed(context: Context, private val ui: Ui, colors: IntArray, private val page: Page) : android.widget.FrameLayout(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pale = Looks.mix(colors[0], colors[5], .15f)
        private val thin = colors[0]
        private val views = page.placed.map { PartView(context, ui, colors, it.part, boxRight = it.boxRight, place = .5f).also { v -> addView(v) } }
        init { setWillNotDraw(false); clipChildren = false; clipToPadding = false }

        private fun sx() = width / page.width
        private fun sy() = height / page.height

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, heightSpec)
            val w = measuredWidth; val h = measuredHeight
            page.placed.forEachIndexed { i, p ->
                val pw = (p.rect.width() * w / page.width).toInt(); val ph = (p.rect.height() * h / page.height).toInt()
                views[i].measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ph, MeasureSpec.EXACTLY))
            }
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            page.placed.forEachIndexed { i, p ->
                val x = (p.rect.left * sx()).toInt(); val y = (p.rect.top * sy()).toInt()
                views[i].layout(x, y, x + views[i].measuredWidth, y + views[i].measuredHeight)
            }
        }

        private fun lines(area: RectF, color: Int, thick: Float, step: Float) {
            paint.color = color
            val l = area.left * sx(); val r = area.right * sx()
            var y = area.top * sy() + thick
            val end = area.bottom * sy()
            while (y + thick <= end) { canvasNow?.drawRoundRect(l, y, r, y + thick, thick / 2, thick / 2, paint); y += step }
        }
        private var canvasNow: Canvas? = null

        override fun onDraw(canvas: Canvas) {
            canvasNow = canvas
            val u = ui.dp(1f).toFloat()
            page.texts.forEach { lines(it, pale, 3f * u, 7f * u) }
            page.commentary?.let { lines(it, thin, 2f * u, 5f * u) }
            canvasNow = null
        }
    }

    /** Thin lines for a commentary printed in smaller letters under the study, in the page's columns. */
    @SuppressLint("ViewConstructor")
    private class Commentary(context: Context, private val ui: Ui, private val color: Int, private val columns: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            val u = ui.dp(1f).toFloat(); val w = width.toFloat(); val h = height.toFloat()
            paint.color = color
            val cols = if (columns > 2) 2 else columns.coerceAtLeast(1)
            val gap = 9 * u; val cw = (w - gap * (cols - 1) - 6 * u) / cols
            var y = 3 * u
            while (y + 2 * u <= h - 2 * u) {
                for (c in 0 until cols) { val x = 3 * u + c * (cw + gap); canvas.drawRoundRect(x, y, x + cw, y + 2 * u, u, u, paint) }
                y += 5.5f * u
            }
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

    /**
     * A part of a column: its lines of text and its box in the outer margin, on a raised tile, so it is plain that the
     * whole part answers a tap (owner, 2026-12-25: "כל קטע הוא כפתור בולט"). [vilna]: a whole page of gemara.
     * [ink]: line, line learned, part learned, box, tick, paper, edge.
     */
    @SuppressLint("ViewConstructor")
    class PartView(context: Context, private val ui: Ui, private val ink: IntArray, private val part: Part,
                   private val boxRight: Boolean, private val place: Float, private val vilna: Boolean = false) : View(context) {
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

        private fun lines(x0: Float, x1: Float, y0: Float, y1: Float, thick: Float, step: Float) {
            var y = y0
            while (y + thick <= y1) { canvas?.drawRoundRect(x0, y, x1, y + thick, thick / 2, thick / 2, paint); y += step }
        }
        private var canvas: Canvas? = null

        override fun onDraw(canvas: Canvas) {
            this.canvas = canvas
            val u = ui.dp(1f).toFloat(); val w = width.toFloat(); val h = height.toFloat()
            paint.style = Paint.Style.FILL
            // the raised tile: its shadow, its face and a thin edge
            val r = 7 * u; val drop = 2 * u
            paint.color = Looks.mix(ink[6], 0xFF000000.toInt(), .18f)
            canvas.drawRoundRect(u, u + drop, w - u, h - u, r, r, paint)
            paint.color = if (checked) ink[2] else Looks.mix(ink[5], ink[2], .35f)
            canvas.drawRoundRect(u, u, w - u, h - u - drop, r, r, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = u; paint.color = Looks.mix(ink[6], ink[5], .35f)
            canvas.drawRoundRect(u * 1.5f, u * 1.5f, w - u * 1.5f, h - u * 1.5f - drop, r, r, paint)
            paint.style = Paint.Style.FILL
            val side = (if (vilna) 22 else 21) * u; val pad = 5 * u
            val bottom = h - drop - pad
            val strong = if (checked) ink[1] else Looks.mix(ink[0], 0xFF000000.toInt(), .22f)
            val soft = if (checked) ink[1] else ink[0]
            if (vilna) {
                // the gemara in the middle, Rashi and Tosafot on its sides, a few lines across under them, the box low on the left
                val top = pad + 2 * u
                val sideW = (w - 2 * pad) * .24f; val gap = 4 * u
                val l0 = pad; val r1 = w - pad
                val cl = l0 + sideW + gap; val cr = r1 - sideW - gap
                paint.color = strong
                canvas.drawRoundRect(cl + (cr - cl) * .28f, top, cr - (cr - cl) * .28f, top + 5 * u, 2 * u, 2 * u, paint)
                val under = bottom - side - 6 * u
                lines(cl, cr, top + 10 * u, under - 18 * u, 3.5f * u, 7.5f * u)
                paint.color = soft
                lines(l0, cl - gap, top + 10 * u, under - 18 * u, 2 * u, 4.5f * u)
                lines(cr + gap, r1, top + 10 * u, under - 18 * u, 2 * u, 4.5f * u)
                lines(l0, r1, under - 12 * u, under, 2 * u, 4.5f * u)
            } else {
                val from = if (boxRight) pad else pad + side + 5 * u
                val to = if (boxRight) w - pad - side - 5 * u else w - pad
                paint.color = soft
                val first = pad + 3 * u; val last = bottom - 4 * u
                val n = ((last - first) / (8 * u)).toInt().coerceIn(1, 9)
                for (i in 0 until n) {
                    val y = if (n == 1) first else first + (last - first - 3.5f * u) * i / (n - 1)
                    canvas.drawRoundRect(from, y, to, y + 3.5f * u, 2 * u, 2 * u, paint)
                }
            }
            // the box
            val x = if (boxRight) w - pad - side else pad
            val y = pad + (bottom - pad - side) * place
            val br = 6 * u; val line = 2 * u
            paint.color = if (checked) ink[3] else ink[5]
            canvas.drawRoundRect(x, y, x + side, y + side, br, br, paint)
            paint.style = Paint.Style.STROKE
            if (checked) {
                paint.color = ink[4]; paint.strokeWidth = 2.4f * u
                tick.reset(); tick.moveTo(x + side * .27f, y + side * .52f); tick.lineTo(x + side * .44f, y + side * .68f); tick.lineTo(x + side * .74f, y + side * .35f)
                canvas.drawPath(tick, paint)
            } else {
                paint.color = ink[3]; paint.strokeWidth = line
                canvas.drawRoundRect(x + line / 2, y + line / 2, x + side - line / 2, y + side - line / 2, br - line / 2, br - line / 2, paint)
            }
            this.canvas = null
        }
    }
}
