// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.style.ImageSpan
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.yeshsade.otzarot.reader.R
import com.yeshsade.otzarot.reader.ReaderApp

/** "שאלות ותשובות": a list of questions; a tap on one opens its answer under it (owner, 2026-12-02; the touches, 2026-12-31). */
class FaqActivity : AppCompatActivity() {
    private lateinit var ui: Ui
    private val open = linkedSetOf<String>()

    private class Entry(val key: String, val question: Int, val answer: Int)
    private val entries = listOf(
        Entry("touch", R.string.faq_touch_q, R.string.faq_touch_a),
        Entry("bookmark", R.string.faq_bookmark_q, R.string.faq_bookmark_a),
        Entry("grip", R.string.faq_grip_q, R.string.faq_grip_a),
        Entry("handle", R.string.faq_handle_q, R.string.faq_handle_a),
        Entry("awake", R.string.faq_awake_q, R.string.faq_awake_a),
        Entry("frame", R.string.faq_frame_q, R.string.faq_frame_a),
        Entry("rotation", R.string.faq_rotation_q, R.string.faq_rotation_a),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        savedInstanceState?.getStringArrayList("open")?.let { open.addAll(it) }
        val root = ui.column().apply { background = ui.canvasBack() }
        val (header, _) = ui.header(getString(R.string.drawer_faq))
        header.addView(ui.headerButton(R.drawable.otzr_ic_close, getString(R.string.action_close)) { finish() }.apply { tag = "faq_close" })
        root.addView(header)
        val list = ui.column().apply { setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(24)) }
        entries.forEach { list.addView(card(it), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(10) }) }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        ui.install(this, root, header)
    }

    private fun card(entry: Entry): View {
        val box = ui.column().apply { background = ui.rounded(ui.colors.card, 18f, border = ui.colors.border); ui.lift(this) }
        val arrow = ImageView(this).apply { setImageResource(R.drawable.ic_arrow_down); imageTintList = ColorStateList.valueOf(ui.colors.accent) }
        val answer = ui.label(words(entry.answer), 16f, ui.colors.ink).apply {
            setPadding(ui.dp(18), 0, ui.dp(18), ui.dp(16)); setLineSpacing(ui.dp(7).toFloat(), 1.1f)
            textDirection = View.TEXT_DIRECTION_LOCALE; tag = "faq_answer_" + entry.key
        }
        fun paint() { val on = entry.key in open; answer.visibility = if (on) View.VISIBLE else View.GONE; arrow.rotation = if (on) 180f else 0f }
        box.addView(ui.row().apply {
            minimumHeight = ui.dp(60); setPadding(ui.dp(18), ui.dp(10), ui.dp(14), ui.dp(10))
            isClickable = true; isFocusable = true; tag = "faq_" + entry.key
            addView(ui.label(getString(entry.question), 17f, ui.colors.ink, true).apply { textDirection = View.TEXT_DIRECTION_LOCALE }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(arrow, LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)).apply { marginStart = ui.dp(8) })
            setOnClickListener { if (!open.add(entry.key)) open.remove(entry.key); paint() }
        })
        box.addView(answer)
        paint()
        return box
    }

    /** Bold where the text has it, and the toolbar's own bookmark in place of ◆. */
    private fun words(id: Int): CharSequence {
        val text = SpannableStringBuilder(getText(id))
        var at = text.indexOf(MARK)
        while (at >= 0) {
            val icon = ContextCompat.getDrawable(this, R.drawable.ic_bookmark)!!.mutate().apply { setTint(ui.colors.accent); setBounds(0, 0, ui.dp(20), ui.dp(20)) }
            text.setSpan(ImageSpan(icon, ImageSpan.ALIGN_BASELINE), at, at + 1, 0)
            at = text.indexOf(MARK, at + 1)
        }
        return text
    }

    override fun onSaveInstanceState(outState: Bundle) { outState.putStringArrayList("open", ArrayList(open)); super.onSaveInstanceState(outState) }

    override fun onUserInteraction() { super.onUserInteraction(); (application as ReaderApp).windowPolicy.touched(this) }

    private companion object { const val MARK = "◆" }
}
