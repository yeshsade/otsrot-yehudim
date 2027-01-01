// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

import android.content.Context
import android.net.Uri
import com.shockwave.pdfium.PdfiumCore

/**
 * Booklets whose week is over (owner, 2026-12-29: "ויחי — יום ראשון שמות בבוקר"): from Sunday morning of the next week
 * the list offers to delete them. Nothing is ever deleted by itself. A booklet's week is told only by its hidden map.
 */
object OldBooklets {
    /** "Morning": before it, Saturday night's reader is still in last week. */
    const val MORNING_HOUR = 6

    /** The Sunday that began the week it is now, as an epoch day; a week begins on Sunday morning. */
    fun thisWeek(epochDay: Long, hour: Int): Long {
        val day = if (hour < MORNING_HOUR) epochDay - 1 else epochDay
        return day - (((day + 4) % 7) + 7) % 7   // 1970-01-01 was a Thursday
    }

    fun isOld(week: String?, thisWeek: Long): Boolean {
        val (y, m, d) = week?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: return false
        return OpenDay.epochDay(y, m, d) + 7 <= thisWeek
    }

    fun now(): Long {
        val (y, m, d) = OpenDay.today()
        return thisWeek(OpenDay.epochDay(y, m, d), java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    }

    /** Reads only the map attached to the file. Null when the file could not be read now. */
    fun weekOf(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            val core = PdfiumCore(context)
            val pdf = core.newDocument(fd)
            try {
                core.getAttachment(pdf, ProgressMap.FILE_NAME)?.let { weekIn(it) } ?: ""
            } finally { core.closeDocument(pdf) }
        }
    }.getOrNull()

    fun weekIn(map: ByteArray): String =
        (ProgressMap.parse(String(map, Charsets.UTF_8)) as? ProgressMap.Result.Ok)?.map?.booklet?.weekStart ?: ""
}
