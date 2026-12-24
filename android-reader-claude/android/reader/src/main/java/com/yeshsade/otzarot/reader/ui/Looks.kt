// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import com.yeshsade.otzarot.reader.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The colours of the app's own screens ("ערכת נושא", owner 2026-12-23/24): the list, the folders, the drawer, the
 * settings and the progress screen — never the reading screen. "ברירת מחדל" is no look at all (null): the app as it
 * always was. The gradients are written exactly as in the boards the owner approved.
 */
class Look(
    val id: String, val name: Int,
    /** Grouped under "שחור" in the chooser. */
    val black: Boolean,
    val dark: Boolean,
    val palette: Palette,
    val canvas: Grad, val halo: Halo?,
    val header: Grad, val headerInk: Int,
    /** The thin metal edge of cards, covers and the top bar. */
    val rim: Grad,
    val card: Grad, val button: Grad,
    /** Words written straight on the background. */
    val onCanvas: Int, val onCanvasMuted: Int,
    /** "קבצים / תיקיות": its groove, and the words not chosen in it. */
    val groove: Int, val grooveInk: Int,
    /** A folder's row: a soft plate where the background alone would not carry the words. */
    val plate: Int?,
    val shadow: Int,
) {
    /** The background is dark where the phone's own bar sits. */
    val darkBottom get() = Looks.inkOver(canvas.colors.last()) == Color.WHITE
}

/** A gradient written as in CSS: "115deg, #111111 0%, #FFFFFF 100%", "to left, …" or "to bottom left, …". */
class Grad(css: String) {
    private val parts = css.split(',').map { it.trim() }
    private val way = parts[0]
    val colors = IntArray(parts.size - 1) { Color.parseColor(parts[it + 1].substringBefore(' ')) }
    private val stops = FloatArray(parts.size - 1) { parts[it + 1].substringAfter(' ').removeSuffix("%").toFloat() / 100f }

    fun shader(b: RectF): Shader {
        val w = b.width().coerceAtLeast(1f); val h = b.height().coerceAtLeast(1f)
        var dx: Float; var dy: Float
        when {
            way == "to left" -> { dx = -1f; dy = 0f }
            way == "to bottom left" -> { val d = hypot(w, h); dx = -h / d; dy = w / d }
            else -> { val a = way.removeSuffix("deg").toFloat() * PI.toFloat() / 180f; dx = sin(a); dy = -cos(a) }
        }
        val half = (abs(w * dx) + abs(h * dy)) / 2f
        dx *= half; dy *= half
        return LinearGradient(b.centerX() - dx, b.centerY() - dy, b.centerX() + dx, b.centerY() + dy, colors, stops, Shader.TileMode.CLAMP)
    }

    companion object {
        fun plain(color: Int) = "#%06X".format(color and 0xFFFFFF).let { Grad("180deg, $it 0%, $it 100%") }
    }
}

/** A soft light at the top of the background: an ellipse of [rx] × [ry] of the screen around [cx], fading out at [end]. */
class Halo(private val color: Int, private val rx: Float, private val ry: Float, private val cx: Float, private val end: Float) {
    fun shader(b: RectF): Shader = RadialGradient(0f, 0f, 1f, intArrayOf(color, color and 0xFFFFFF), floatArrayOf(0f, end), Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply { setScale(b.width() * rx, b.height() * ry); postTranslate(b.left + b.width() * cx, b.top) })
    }
}

/** A surface of a look: a gradient, with a metal edge round it or only under it, and rounded corners. */
class Panel(
    private val fill: Grad, private val rim: Grad? = null, private val rimWidth: Float = 0f,
    private val radii: FloatArray = FloatArray(4), private val rimBelowOnly: Boolean = false, private val halo: Halo? = null,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outer = Path(); private val inner = Path()
    private val box = RectF()

    private fun shape(path: Path, b: RectF, less: Float) {
        path.reset()
        val r = FloatArray(8) { (radii[it / 2] - less).coerceAtLeast(0f) }
        path.addRoundRect(b, r, Path.Direction.CW)
    }

    override fun onBoundsChange(bounds: Rect) {
        box.set(bounds)
        shape(outer, box, 0f)
        rim?.let { edge.shader = it.shader(box) }
        val w = if (rim == null) 0f else rimWidth
        val inside = if (rimBelowOnly) RectF(box.left, box.top, box.right, box.bottom - w) else RectF(box).apply { inset(w, w) }
        shape(inner, inside, w)
        insideBox.set(inside)
        paint.shader = fill.shader(inside)
        halo?.let { light.shader = it.shader(inside) }
    }

    /** The same corner all round is drawn as a rectangle, which the phone does much faster than a free shape. */
    private val even = radii.all { it == radii[0] }
    private val insideBox = RectF()

    override fun draw(canvas: Canvas) {
        val r = radii[0]; val less = if (rim == null) 0f else rimWidth
        if (rim != null) { if (even) canvas.drawRoundRect(box, r, r, edge) else canvas.drawPath(outer, edge) }
        for (p in arrayOf(paint, light)) {
            if (p === light && halo == null) continue
            if (even && r == 0f) canvas.drawRect(insideBox, p)
            else if (even) (r - less).coerceAtLeast(0f).let { canvas.drawRoundRect(insideBox, it, it, p) }
            else canvas.drawPath(inner, p)
        }
    }

    override fun getOutline(outline: Outline) {
        if (radii.all { it == radii[0] }) outline.setRoundRect(bounds, radii[0])
        else if (Build.VERSION.SDK_INT >= 30) outline.setPath(outer)
        else @Suppress("DEPRECATION") outline.setConvexPath(outer)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; edge.alpha = alpha; light.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; edge.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

object Looks {
    const val DEFAULT = "default"

    private fun c(v: String) = Color.parseColor(v)
    private const val WHITE = Color.WHITE

    private fun black(id: String, name: Int, halo: String, edge: String, a: String, b: String, light: String, c1: String,
                      button: String, buttonSolid: String, buttonInk: String, label: String, accent: String, selection: String, border: String) = Look(
        id, name, black = true, dark = true,
        palette = Palette(canvas = c("#0B0B0E"), card = c("#17181D"), header = c("#15161B"), ink = c("#F6F7FA"), muted = c("#AEB2BD"),
            accent = c(accent), border = c(border), selection = c(selection), page = c("#17181D"), button = c(buttonSolid), buttonInk = c(buttonInk)),
        canvas = Grad("180deg, #14151A 0%, #08080A 48%, #030304 100%"), halo = Halo(c(halo), 1.2f, .48f, .5f, .72f),
        header = Grad("112deg, #050506 0%, #15161B 34%, $edge 50%, #15161B 66%, #050506 100%"), headerInk = WHITE,
        rim = Grad("115deg, $a 0%, $b 24%, $light 42%, $b 60%, $a 80%, $b 100%"),
        card = Grad("135deg, $c1 0%, #15161A 48%, #0B0B0E 100%"), button = Grad(button),
        onCanvas = c(label), onCanvasMuted = c("#AEB2BD"), groove = 0x80000000.toInt(), grooveInk = c(label), plate = null, shadow = Color.BLACK)

    val all: List<Look> = listOf(
        black("black", R.string.look_black, "#3B3E48", "#4A4D58", "#3E424C", "#8D94A1", "#FFFFFF", "#2A2C33",
            "115deg, #C9CED6 0%, #FFFFFF 42%, #B4BAC5 100%", "#E4E7EC", "#0B0B0E", "#FFFFFF", "#D5DAE4", "#2D2F37", "#34363F"),
        black("sapphire", R.string.look_sapphire, "#152C66", "#23407F", "#1B3270", "#4C74D0", "#C6D8FF", "#1B2338",
            "125deg, #6E97F5 0%, #2F57BE 45%, #16306F 100%", "#2F57BE", "#FFFFFF", "#DCE6FF", "#A9C3FF", "#1E2A49", "#28365C"),
        black("crimson", R.string.look_crimson, "#45164F", "#5E2470", "#4A1B5A", "#A05BBE", "#F0D2FF", "#291D30",
            "125deg, #BE7BDC 0%, #7E3A9E 45%, #45185B 100%", "#7E3A9E", "#FFFFFF", "#F3E2FB", "#DDB3F0", "#36213F", "#472B53"),
        "115deg, #7E8791 0%, #D5DAE0 22%, #FFFFFF 42%, #AEB6C0 60%, #7B848F 80%, #E8ECF0 100%".let { platinum -> Look(
            "gray", R.string.look_gray, black = false, dark = false,
            palette = Palette(canvas = c("#DDE1E7"), card = c("#F1F3F6"), header = c("#434B56"), ink = c("#171B21"), muted = c("#48505B"),
                accent = c("#2B4A73"), border = c("#C3CAD3"), selection = c("#D9DFE7"), page = c("#F1F3F6"), button = c("#C6CCD4"), buttonInk = c("#171B21")),
            canvas = Grad("165deg, #59616C 0%, #3A414A 48%, #23282F 100%"), halo = Halo(c("#8E98A5"), 1.3f, .5f, .8f, .68f),
            header = Grad("110deg, #20252C 0%, #4B545F 38%, #7D8793 52%, #434B56 68%, #1D2228 100%"), headerInk = WHITE,
            rim = Grad(platinum), card = Grad("135deg, #FFFFFF 0%, #E9ECF0 50%, #CBD1D9 100%"), button = Grad(platinum),
            onCanvas = WHITE, onCanvasMuted = c("#E3E7EC"), groove = 0x66101419, grooveInk = WHITE, plate = 0x4014181E, shadow = c("#0A0D12")) },
        Look("cream", R.string.look_cream, black = false, dark = false,
            palette = Palette(canvas = c("#FBF3E0"), card = c("#FFFCF5"), header = c("#EDD092"), ink = c("#14234A"), muted = c("#565F7A"),
                accent = c("#7A5710"), border = c("#EBD9B0"), selection = c("#F8EACB"), page = c("#FFFCF5"), button = c("#1B2F66"), buttonInk = c("#FFF3D2")),
            canvas = Grad("170deg, #FFFCF4 0%, #FBF0D9 50%, #F0D9A8 100%"), halo = Halo(WHITE, 1.2f, .44f, .2f, .7f),
            header = Grad("112deg, #E5C27A 0%, #F6E2B2 26%, #FFFAEA 44%, #EDD092 64%, #D9B05C 100%"), headerInk = c("#14234A"),
            rim = Grad("115deg, #C79A45 0%, #F0D595 24%, #FFFBEB 42%, #E2BC6B 62%, #BE8F3A 82%, #F4DFA9 100%"),
            card = Grad("135deg, #FFFFFF 0%, #FFFCF5 50%, #FBEFD6 100%"), button = Grad("135deg, #3A5597 0%, #1B2F66 45%, #0D1A3D 100%"),
            onCanvas = c("#14234A"), onCanvasMuted = c("#565F7A"), groove = 0xB3FFFFFF.toInt(), grooveInk = c("#14234A"), plate = null, shadow = c("#967024")),
        Look("vanilla", R.string.look_vanilla, black = false, dark = false,
            palette = Palette(canvas = c("#FFF9E6"), card = c("#FFFEFA"), header = c("#FFF0BD"), ink = c("#33290F"), muted = c("#6B6048"),
                accent = c("#7D5D0C"), border = c("#F1E2B0"), selection = c("#FFF1C4"), page = c("#FFFEFA"), button = c("#F2CB57"), buttonInk = c("#3B2D08")),
            canvas = Grad("to bottom left, #FFFFFF 0%, #FFF8E0 38%, #FFEFBA 72%, #FFE48F 100%"), halo = null,
            header = Grad("to left, #FFFFFF 0%, #FFF4D0 50%, #FFE79C 100%"), headerInk = c("#4A3A10"),
            rim = Grad("to bottom left, #FBEFC6 0%, #EFD68C 50%, #E3BF5C 100%"),
            card = Grad("to bottom left, #FFFFFF 0%, #FFFFFF 50%, #FFF6D9 100%"), button = Grad("135deg, #FFE99F 0%, #F2CB57 55%, #E3B23A 100%"),
            onCanvas = c("#4A3A10"), onCanvasMuted = c("#6B6048"), groove = 0xB3FFFFFF.toInt(), grooveInk = c("#4A3A10"), plate = null, shadow = c("#AA8728")),
        Look("evening", R.string.look_evening, black = false, dark = false,
            palette = Palette(canvas = c("#E6EFF1"), card = c("#FEFEF6"), header = c("#005AA7"), ink = c("#0B2A48"), muted = c("#4A6075"),
                accent = c("#005AA7"), border = c("#C9DAE0"), selection = c("#DDEAF1"), page = c("#FEFEF6"), button = c("#005AA7"), buttonInk = WHITE),
            canvas = Grad("to bottom left, #FFFDE4 0%, #C3D6CF 30%, #6FA1C4 62%, #005AA7 100%"), halo = null,
            header = Grad("to left, #2C73B0 0%, #005AA7 60%, #004A8C 100%"), headerInk = WHITE,
            rim = Grad("to bottom left, #FFFDE4 0%, #C9DAD5 50%, #6FA1C4 100%"),
            card = Grad("to bottom left, #FFFFFF 0%, #FFFEF2 50%, #E3EDF0 100%"), button = Grad("135deg, #2E86CF 0%, #005AA7 55%, #003F78 100%"),
            onCanvas = c("#0B2A48"), onCanvasMuted = c("#0B2A48"), groove = 0xB8FFFFFF.toInt(), grooveInk = c("#0B2A48"), plate = 0x99FFFFFF.toInt(), shadow = c("#00325F")),
        Look("sunset", R.string.look_sunset, black = false, dark = false,
            palette = Palette(canvas = c("#F1EAF1"), card = c("#FFFBFC"), header = c("#6C5B7B"), ink = c("#2A2338"), muted = c("#5F5870"),
                accent = c("#9A3F5C"), border = c("#E1D5E0"), selection = c("#F5E5EB"), page = c("#FFFBFC"), button = c("#9A4F70"), buttonInk = WHITE),
            canvas = Grad("to bottom left, #C06C84 0%, #A5668A 18%, #6C5B7B 52%, #355C7D 100%"), halo = null,
            header = Grad("to left, #A85A76 0%, #6C5B7B 50%, #2C4F6E 100%"), headerInk = WHITE,
            rim = Grad("to bottom left, #F4C3CE 0%, #C9B3CC 50%, #9DB6CB 100%"),
            card = Grad("to bottom left, #FFFFFF 0%, #FFFAFB 50%, #EEE9F2 100%"), button = Grad("135deg, #C06C84 0%, #9A4F70 50%, #6C4A74 100%"),
            onCanvas = WHITE, onCanvasMuted = WHITE, groove = 0xD1FFFFFF.toInt(), grooveInk = c("#2A2338"), plate = 0x4D2A2338, shadow = c("#1E1937")),
    )

    fun of(id: String): Look? = all.firstOrNull { it.id == id }

    /** [a] with [share] of [b] in it. */
    fun mix(a: Int, b: Int, share: Float): Int {
        fun one(x: Int, y: Int) = (x + (y - x) * share + .5f).toInt().coerceIn(0, 255)
        return Color.rgb(one(Color.red(a), Color.red(b)), one(Color.green(a), Color.green(b)), one(Color.blue(a), Color.blue(b)))
    }

    /** What is written over a surface of this colour. */
    fun inkOver(color: Int) = if (Color.red(color) * .299f + Color.green(color) * .587f + Color.blue(color) * .114f > 150) c("#14151A") else WHITE
}
