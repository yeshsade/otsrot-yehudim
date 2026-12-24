// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.ui

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import com.github.barteksc.pdfviewer.PDFView
import com.yeshsade.otzarot.reader.data.PageMode

/**
 * The colour of the paper over the pages in the light page modes. It began as a hint of warm paper, so the screen is
 * easier on the eyes (owner, 2026-11-03: "ממש לא נח לי. ובקובץ הפיזי כל כך נח"), measured from a photo of the printed
 * booklet beside a white sheet. Multiplied over the page, so black text stays black. The dark modes are drawn by the
 * engine itself.
 */
class PaperTint(private val pdfView: PDFView) {
    var mode: () -> PageMode = { PageMode.WHITE }

    private val multiply = Paint().apply {
        if (Build.VERSION.SDK_INT >= 29) blendMode = BlendMode.MULTIPLY
        else xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    }
    /** Before Android 10 the booklet's paper stays the thin warm veil it was. */
    private val veil = Paint().apply { color = Color.argb(65, 251, 235, 200) }
    private val box = RectF()

    fun draw(canvas: Canvas) {
        val now = mode()
        if (now.dark || now == PageMode.WHITE) return
        val range = pdfView.visiblePageRange ?: return
        val paint = if (now == PageMode.CREAM && Build.VERSION.SDK_INT < 29) veil else multiply.apply { color = now.paper }
        for (page in range[0]..range[1]) {
            if (!pdfView.isPageOpen(page)) continue
            val size = pdfView.getFrameSize(page) ?: continue
            box.set(0f, 0f, size[0], size[1])
            val inView = pdfView.frameRectToView(page, box) ?: continue
            canvas.drawRect(inView, paint)
        }
    }
}
