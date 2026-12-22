package com.quickkeyboard.ime

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

sealed class ClipboardEntry {
    data class Text(val value: String) : ClipboardEntry()
    data class Image(val id: String, val mime: String) : ClipboardEntry()
}

/** Private, read-only provider. Android grants the selected receiving app access
 * to one image URI through INPUT_CONTENT_GRANT_READ_URI_PERMISSION. */
class ClipboardImageProvider : ContentProvider() {
    companion object {
        fun directory(context: Context): File =
            File(context.cacheDir, "clipboard-images").apply { mkdirs() }
        fun uri(context: Context, id: String, mime: String): Uri =
            Uri.Builder().scheme("content").authority(context.packageName + ".clipboard")
                .appendPath(id).appendQueryParameter("mime", mime).build()
        private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }

    override fun onCreate(): Boolean = true

    private fun file(uri: Uri): File {
        val id = uri.pathSegments.singleOrNull()?.takeIf(idPattern::matches)
            ?: throw FileNotFoundException("Invalid clipboard item")
        return File(directory(requireNotNull(context)), id).takeIf { it.isFile }
            ?: throw FileNotFoundException("Clipboard image no longer available")
    }
    override fun getType(uri: Uri): String =
        uri.getQueryParameter("mime")?.takeIf { it.startsWith("image/") } ?: "application/octet-stream"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read-only clipboard")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri)
        val columns = projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns.toTypedArray()).apply {
            addRow(columns.map {
                when (it) {
                    OpenableColumns.DISPLAY_NAME -> "clipboard." + getType(uri).substringAfter('/').replace("jpeg", "jpg")
                    OpenableColumns.SIZE -> f.length()
                    else -> null
                }
            }.toTypedArray())
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
