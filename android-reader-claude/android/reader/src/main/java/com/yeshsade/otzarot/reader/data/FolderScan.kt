// Lean Otzarot reader. License: GPLv3.
package com.yeshsade.otzarot.reader.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File

/**
 * "סריקת תיקיות" (owner, 2026-11-22: "שתיהן"; built 2026-12-16): which folders the list is filled from.
 * With access to all files the folders are the ones PDFs were found in; without it (the store version) they are
 * the folders the reader gave through Android's folder picker, WhatsApp's first.
 */
object FolderScan {
    data class Folder(val key: String, val name: String, val where: String?, val files: Int, val whatsApp: Boolean)

    fun key(dir: File?): String = dir?.absolutePath ?: ""
    fun key(tree: Uri): String = tree.toString()

    /** Every folder that can be switched, found PDFs counted. Slow (walks the device): call off the main thread. */
    fun folders(context: Context, settings: Settings): List<Folder> {
        if (AllFiles.granted(context)) {
            val root = Environment.getExternalStorageDirectory().absolutePath
            val waFolders = DeviceScan.whatsAppFolders().map { it.absolutePath }.toSet()
            return DeviceScan.all(context).groupBy { it.file.parentFile?.absolutePath ?: "" }
                .map { (path, files) ->
                    val dir = File(path)
                    val parent = dir.parentFile?.absolutePath?.removePrefix(root)?.trim('/')
                        ?.split('/')?.lastOrNull()?.takeIf { it.isNotBlank() }
                    Folder(path, dir.name, parent?.let { "$it › ${dir.name}" }, files.size, path in waFolders)
                }
                .sortedWith(compareByDescending<Folder> { it.whatsApp }.thenByDescending { it.files })
        }
        return WhatsAppFolder.grantedTrees(context, settings).map { tree ->
            Folder(key(tree), WhatsAppFolder.name(tree), null, WhatsAppFolder.list(context, tree).size, WhatsAppFolder.isWhatsApp(tree))
        }
    }
}
