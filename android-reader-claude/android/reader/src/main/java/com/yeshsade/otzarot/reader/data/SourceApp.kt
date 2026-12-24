// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

import android.content.Context
import android.net.Uri

/**
 * Which app a file was opened from, so the folders view can call its folder by the app's name (owner, 2026-12-24:
 * "פשוט לכתוב את שם האפליקציה" — "Gmail"). Told by the address of the file, or by the app that sent the reader here.
 */
class SourceApp(val id: String, val name: String) {
    companion object {
        fun of(context: Context, file: Uri, from: Uri?): SourceApp? {
            val own = context.packageName
            val byFile = file.authority?.takeIf { file.scheme == "content" }?.let { authority ->
                runCatching { context.packageManager.resolveContentProvider(authority, 0)?.packageName }.getOrNull() ?: known(authority)
            }
            val bySender = from?.takeIf { it.scheme == "android-app" }?.host
            return pick(byFile, bySender, own)?.let { id -> name(context, id)?.let { SourceApp(id, it) } }
        }

        /** The app that holds the file says most; the phone's own storage, or its "open with" window, say nothing. */
        fun pick(byFile: String?, bySender: String?, own: String): String? =
            listOf(byFile, bySender).firstOrNull { it != null && it != own && !silent(it) }

        private fun silent(id: String) = id == "android" || id.startsWith("com.android.providers.") || id == "com.google.android.providers.media.module" ||
            id == "com.android.externalstorage" || id == "com.android.mtp" || id == "com.android.intentresolver" || id == "com.android.shell" ||
            id.endsWith("documentsui")

        /** A file opened long ago: its app may be gone from the phone, or hidden from this one. */
        fun known(authority: String): String? = NAMES.keys.firstOrNull { authority == it || authority.startsWith("$it.") }

        private fun name(context: Context, id: String): String? = NAMES[id] ?: runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() && it != id }

        fun isWhatsApp(id: String?) = id == "com.whatsapp" || id == "com.whatsapp.w4b"

        private val NAMES = mapOf("com.google.android.gm" to "Gmail", "com.google.android.apps.docs" to "Google Drive",
            "com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp", "org.telegram.messenger" to "Telegram",
            "com.microsoft.office.outlook" to "Outlook", "com.dropbox.android" to "Dropbox", "com.android.chrome" to "Chrome")
    }
}
