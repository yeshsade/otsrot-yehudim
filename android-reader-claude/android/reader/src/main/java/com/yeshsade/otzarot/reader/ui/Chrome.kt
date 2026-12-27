// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yeshsade.otzarot.reader.data.FramePolicy
import com.yeshsade.otzarot.reader.data.Settings

/**
 * The reading screen's frame: the top bar, the toolbar and the page handle, together with the phone's own
 * bars, shown and hidden as one (owner's decisions 2026-10-14, "like MX Player"). While hidden, a thin
 * [InfoLine] can show the page, the battery and the time.
 *
 * Owner, 2026-12-27 ("בזמן הלימוד לא יהיה כלום"): while studying the screen is clean. A tap brings the buttons, a second
 * one the frame as well, and the next clears it all; so do reading on and the set time.
 */
class Chrome(
    private val window: Window,
    private val root: View,
    /** Slides up when hiding. */
    private val top: View,
    /** Slides down when hiding. */
    private val bottom: View,
    /** Fade out when hiding (the page handle, unless it stays on screen). */
    private val faders: List<View>,
    private val info: InfoLine,
    private val settings: Settings,
) {
    private val main = Handler(Looper.getMainLooper())
    private val hideLater = Runnable { hide() }
    private val bars = WindowCompat.getInsetsController(window, root).apply {
        // a swipe from the edge brings the phone's buttons back for a moment, so nobody gets stuck
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    val mode: String = settings.frameMode
    /** The frame is up. */
    var shown = true
        private set
    /** The buttons over the page are up (they are, whenever the frame is). */
    var buttons = false
        private set

    /** Called after the frame starts showing or hiding. */
    var changed: () -> Unit = {}

    /** A clean screen, without a flash of the frame first; where the frame never hides, only the buttons are away. */
    fun start() {
        if (!FramePolicy.canHide(mode)) { show(); buttons = false; stop(); changed(); return }
        (listOf(top, bottom) + faders).forEach { it.alpha = 0f; it.visibility = View.INVISIBLE }
        hide()
    }

    /** A tap on the page: the buttons, then the frame too, then nothing. */
    fun tapped() = when {
        !buttons -> { buttons = true; schedule(); changed() }
        !shown -> show()
        else -> hide()
    }

    /** All parts that come and go (for tests). */
    val parts get() = listOf(top, bottom) + faders

    fun show() {
        shown = true; buttons = true
        // smooth, a quarter of a second (owner's decision): bars slide back in and the handle fades in
        top.animateIn(); bottom.animateIn(); faders.forEach { it.animateIn() }
        info.animate().cancel()
        info.animate().alpha(0f).setDuration(DURATION).withEndAction { if (shown) info.visibility = View.GONE }.start()
        bars.show(WindowInsetsCompat.Type.systemBars())
        schedule()
        changed()
    }

    fun hide() {
        main.removeCallbacks(hideLater)
        buttons = false
        if (!FramePolicy.canHide(mode)) { changed(); return }
        shown = false
        top.animateOut(translateY = -(top.height.toFloat()))
        bottom.animateOut(translateY = bottom.height.toFloat() + ((bottom.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0))
        faders.forEach { it.animateOut(translateY = 0f) }
        if (info.hasContent) {
            info.refresh()
            info.alpha = 0f
            info.visibility = View.VISIBLE
            info.animate().cancel()
            info.animate().alpha(1f).setDuration(DURATION).start()
        } else info.visibility = View.GONE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        changed()
    }

    private fun View.animateIn() {
        animate().cancel()
        visibility = View.VISIBLE
        animate().translationY(0f).alpha(1f).setDuration(DURATION)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private fun View.animateOut(translateY: Float) {
        animate().cancel()
        animate().translationY(translateY).alpha(0f).setDuration(DURATION)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { if (!shown) visibility = View.INVISIBLE }.start()
    }

    /** The reader used the frame (a button, the handle): give it the full time again. */
    fun used() {
        if (buttons) schedule()
    }

    /** Keeps the frame up while something needs it (a dialog, dragging the handle). */
    fun hold() = main.removeCallbacks(hideLater)

    fun stop() = main.removeCallbacks(hideLater)

    private companion object { const val DURATION = 250L }

    private fun schedule() {
        main.removeCallbacks(hideLater)
        // where the frame always stays, the buttons still go by themselves
        val delay = FramePolicy.hideAfterMillis(if (FramePolicy.canHide(mode)) mode else FramePolicy.AUTO, settings.frameSeconds) ?: return
        main.postDelayed(hideLater, delay)
    }
}

/** The thin line shown while the frame is hidden: page on one side, battery and time on the other. */
@SuppressLint("ViewConstructor")
class InfoLine(context: Context, private val settings: Settings) : LinearLayout(context) {
    private val page = text()
    private val status = text()
    private var pageText = ""
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = refresh()
    }
    private var listening = false

    val hasContent get() = settings.infoPage || settings.infoBattery || settings.infoClock

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(0x99000000.toInt())
        val pad = (12 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 4, pad, pad / 4)
        addView(page, LayoutParams(0, -2, 1f))
        addView(status, LayoutParams(-2, -2))
        visibility = GONE
        tag = "info_line"
    }

    private fun text() = TextView(context).apply {
        textSize = 12f
        setTextColor(Color.WHITE)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    /**
     * [height]: the line is at least this tall, so the camera sits inside it. [side]: the room from each edge of the
     * screen to the camera; each side's text keeps to it. 0, 0: no camera in the line (owner, 2026-12-02).
     */
    fun aroundCamera(height: Int, side: Int) {
        minimumHeight = height
        val room = side - paddingLeft - (8 * resources.displayMetrics.density).toInt()
        cameraRoom = if (side > 0 && room > 0) room else 0
        if (cameraRoom > 0) {
            // each side keeps to its own part; the camera sits in the free room between them (onMeasure)
            page.layoutParams = LayoutParams(room, -2)
            status.layoutParams = LayoutParams(room, -2)
            status.gravity = Gravity.END
        } else {
            page.layoutParams = LayoutParams(0, -2, 1f)
            status.layoutParams = LayoutParams(-2, -2)
            status.gravity = Gravity.START
        }
        requestLayout()
        tag = if (side > 0 && room > 0) "info_line:camera" else "info_line"
    }

    private var cameraRoom = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val lp = status.layoutParams as LayoutParams
        val gap = if (cameraRoom > 0) maxOf(0, MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight - 2 * cameraRoom) else 0
        // the room between the two sides, on the side of the status that faces the page
        if (layoutDirection == LAYOUT_DIRECTION_RTL) { lp.rightMargin = gap; lp.leftMargin = 0 } else { lp.leftMargin = gap; lp.rightMargin = 0 }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setPage(text: String) {
        pageText = text
        if (visibility == VISIBLE) refresh()
    }

    fun refresh() {
        page.text = if (settings.infoPage) pageText else ""
        val parts = mutableListOf<String>()
        if (settings.infoBattery) battery()?.let { parts += "$it%" }
        if (settings.infoClock) parts += android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date())
        status.text = parts.joinToString("   ")
    }

    private fun battery(): Int? {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) level * 100 / scale else null
    }

    /** Keep battery and time current while the screen is in front. */
    fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            refresh()
        } else runCatching { context.unregisterReceiver(receiver) }
    }
}
