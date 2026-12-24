// Lean Otzarot reader. Visual language "B" chosen by the owner: deep header with rounded bottom
// corners, filled icons, strong button, floating reading bar; Noto Sans Hebrew. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.yeshsade.otzarot.reader.R
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

data class Palette(
    val canvas: Int, val card: Int, val header: Int, val ink: Int, val muted: Int,
    val accent: Int, val border: Int, val selection: Int, val page: Int, val button: Int, val buttonInk: Int,
)

/**
 * Shared building blocks so every screen looks the same. On the reading screen the page itself never takes the chosen
 * look, but everything around it does — the bars, the arrow's balls, the handle, the target button, the bubbles —
 * also at night (owner, 2026-12-24, "כן"). With "ברירת מחדל" its bars are dark with the dark pages, as they always were.
 */
class Ui(private val context: Context, themed: Boolean = context !is ReaderActivity) {
    private val settings = (context.applicationContext as com.yeshsade.otzarot.reader.ReaderApp).settings
    /** The chosen look; null = "ברירת מחדל". [themed] false (the reading screen): without a look, night follows the page. */
    val look: Look? = Looks.of(settings.look)
    val night = look?.dark ?: if (themed) context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        else settings.readingMode.dark
    val colors = look?.palette ?: if (night)
        Palette(c("#171720"), c("#24232F"), c("#252047"), c("#F2EFF9"), c("#C1BBD0"), c("#C5B8FF"), c("#3E394C"), c("#443C64"), c("#1E1D26"), c("#C5B8FF"), c("#1C1830"))
    else
        Palette(c("#F1F0F8"), Color.WHITE, c("#342C69"), c("#252438"), c("#646279"), c("#57479F"), c("#E0DCEB"), c("#EEEAF9"), Color.WHITE, c("#57479F"), Color.WHITE)

    val font: Typeface = Fonts.regular(context)
    val medium: Typeface = Fonts.medium(context)
    val heading: Typeface = Fonts.heading(context)

    /** Icons and words on the top bar, and words written straight on the background. */
    val headerInk = look?.headerInk ?: Color.WHITE
    val onCanvas = look?.onCanvas ?: colors.ink
    val onCanvasMuted = look?.onCanvasMuted ?: colors.muted
    val onCanvasAccent = look?.onCanvas ?: colors.accent
    /** On a spot filled with the accent colour. */
    val onAccent = if (look == null) Color.WHITE else Looks.inkOver(colors.accent)

    /** The background of a whole screen. */
    fun canvasBack(): Drawable = look?.let { Panel(it.canvas, halo = it.halo) } ?: android.graphics.drawable.ColorDrawable(colors.canvas)

    /** A cover's thin metal frame, in a look. */
    fun frame(cover: android.widget.ImageView, radius: Float) {
        val l = look
        if (l == null) { cover.background = rounded(colors.selection, radius); return }
        val p = dp(1.5f)
        cover.background = Panel(Grad.plain(l.palette.selection), l.rim, p.toFloat(), FloatArray(4) { dp(radius).toFloat() })
        cover.setPadding(p, p, p, p); cover.cropToPadding = true
    }

    /** A card floats a little above a look's background. */
    fun lift(card: View) {
        val l = look ?: return
        card.elevation = dp(4).toFloat()
        if (android.os.Build.VERSION.SDK_INT >= 28) { card.outlineSpotShadowColor = l.shadow; card.outlineAmbientShadowColor = l.shadow }
    }

    fun dp(v: Int) = dp(v.toFloat())
    fun dp(v: Float) = (v * context.resources.displayMetrics.density + .5f).toInt()

    fun row() = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun label(value: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        typeface = if (bold) medium else font
    }

    /** A rounded surface. In a look, the card, the button and the top bar get their gradient and metal edge. */
    fun rounded(color: Int, radius: Float, border: Int? = null, topOnly: Boolean = false, bottomOnly: Boolean = false): Drawable {
        val r = dp(radius).toFloat()
        look?.let { l ->
            val four = if (topOnly) floatArrayOf(r, r, 0f, 0f) else if (bottomOnly) floatArrayOf(0f, 0f, r, r) else FloatArray(4) { r }
            when (color) {
                l.palette.card -> return Panel(l.card, l.rim, dp(1).toFloat(), four)
                l.palette.button -> return Panel(l.button, radii = four)
                l.palette.header -> return Panel(l.header, l.rim, dp(2).toFloat(), four, rimBelowOnly = true)
            }
        }
        return GradientDrawable().apply {
            setColor(color)
            cornerRadii = when {
                topOnly -> floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                bottomOnly -> floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
                else -> FloatArray(8) { r }
            }
            border?.let { setStroke(dp(1), it) }
        }
    }

    /** A rounded surface of just this colour, in every look. */
    fun plain(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    /** Square 48dp header button (touch target suitable for older readers). */
    fun headerButton(icon: Int, description: String, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(headerInk)
        contentDescription = description
        background = rounded((headerInk and 0xFFFFFF) or 0x22000000, 14f)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) }
        setOnClickListener { action() }
    }

    /** The deep header with rounded bottom corners. Returns (header, titleColumn). */
    fun header(title: String, subtitle: String? = null): Pair<LinearLayout, LinearLayout> {
        val header = row().apply {
            setPadding(dp(16), 0, dp(12), dp(14))
            background = rounded(colors.header, 26f, bottomOnly = true)
            minimumHeight = dp(84)
        }
        val titles = column()
        titles.addView(label(title, 24f, headerInk, true).apply { typeface = heading; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        subtitle?.let { titles.addView(label(it, 13f, c("#D9D3F2")).apply { tag = "subtitle" }) }
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        return header to titles
    }

    /**
     * The top bar (owner, 2026-10-17/18): on the left ☰, and next to it the search and day/night buttons;
     * on the right, undo and redo on the reading screen. Everything quiet — "but delicate": thin white icons
     * with no box around them. Returns (header, left, right): [left] already holds ☰.
     */
    fun menuBar(context: Context, openMenu: () -> Unit): Triple<LinearLayout, LinearLayout, LinearLayout> {
        val header = row().apply {
            // ☰ is on the physical left in Hebrew and English alike
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(8), 0, dp(8), dp(8))
            background = rounded(colors.header, 22f, bottomOnly = true)
            minimumHeight = dp(60)
        }
        val left = row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        left.addView(quietButton(R.drawable.ic_menu, context.getString(R.string.menu_open), openMenu).apply { tag = "menu_button" })
        header.addView(left, LinearLayout.LayoutParams(-2, -2))
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        val right = row().apply { layoutDirection = View.LAYOUT_DIRECTION_LOCALE }
        header.addView(right, LinearLayout.LayoutParams(-2, -2))
        return Triple(header, left, right)
    }

    /** A quiet button for the top bar: a thin white icon, no box around it, dimmed while it can't be used. */
    fun quietButton(icon: Int, description: String, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf((headerInk and 0xFFFFFF) or 0xEE000000.toInt())
        contentDescription = description
        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf((headerInk and 0xFFFFFF) or 0x26000000), null, rounded(Color.WHITE, 22f))
        setPadding(dp(11), dp(11), dp(11), dp(11))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(2); marginEnd = dp(2) }
        setOnClickListener { action() }
    }

    /** The arrow that took the moon's place (owner, 2026-12-24): it opens a small panel of the view's options. */
    fun arrowButton(open: () -> Unit) = quietButton(R.drawable.ic_arrow_down, context.getString(R.string.view_options), open)
        .apply { tag = "arrow_button" }

    /** Edge-to-edge with the header painted under the status bar. */
    fun install(activity: Activity, root: LinearLayout, header: View) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            header.setPadding(header.paddingLeft, bars.top + dp(8), header.paddingRight, header.paddingBottom)
            root.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        activity.setContentView(root)
        WindowCompat.getInsetsController(activity.window, root).isAppearanceLightStatusBars = headerInk != Color.WHITE
        WindowCompat.getInsetsController(activity.window, root).isAppearanceLightNavigationBars = !(look?.darkBottom ?: night)
        ViewCompat.requestApplyInsets(root)
    }

    fun rtl(language: String?) = (language ?: androidx.core.os.ConfigurationCompat.getLocales(context.resources.configuration)[0]?.language) in setOf("he", "iw")

    companion object {
        fun c(value: String) = Color.parseColor(value)
    }
}

/** The Hebrew fonts, loaded once for the whole app (loading them for every screen slowed moving between screens). */
object Fonts {
    @Volatile private var loaded: Array<Typeface>? = null

    private fun all(context: Context): Array<Typeface> = loaded ?: synchronized(this) {
        loaded ?: context.applicationContext.assets.let { a ->
            arrayOf(
                Typeface.createFromAsset(a, "fonts/NotoSansHebrew-Regular.ttf"),
                Typeface.createFromAsset(a, "fonts/NotoSansHebrew-Medium.ttf"),
                Typeface.createFromAsset(a, "fonts/NotoSansHebrew-SemiBold.ttf"),
            )
        }.also { loaded = it }
    }

    fun regular(context: Context) = all(context)[0]
    fun medium(context: Context) = all(context)[1]
    fun heading(context: Context) = all(context)[2]
}
