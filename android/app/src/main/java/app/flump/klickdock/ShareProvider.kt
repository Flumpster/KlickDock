package app.flump.klickdock

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands one file from the app's private share folder to another app (Google Drive, Dropbox, OneDrive and so on)
 * through Android's share list. Only files in that folder can be reached, and only by apps the share gave access to.
 */
class ShareProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "app.flump.klickdock.share"
        const val PHOTO = "note-photo-"   // the only files another app (the camera) may write
        /** What kind of file a name says it is, null when that isn't known. */
        fun kind(name: String): String? = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        fun dir(ctx: android.content.Context): File = File(ctx.cacheDir, "share").also { it.mkdirs() }
        fun uriFor(name: String): Uri = Uri.parse("content://$AUTHORITY/" + Uri.encode(name))
    }

    private fun fileFor(uri: Uri): File {
        val name = uri.lastPathSegment ?: throw FileNotFoundException()
        val d = dir(context!!)
        val f = File(d, name)
        if (f.canonicalFile.parentFile != d.canonicalFile || !f.exists()) throw FileNotFoundException()
        return f
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        fileFor(uri).let { f -> ParcelFileDescriptor.open(f, if (mode.contains('w') && f.name.startsWith(PHOTO)) ParcelFileDescriptor.parseMode(mode) else ParcelFileDescriptor.MODE_READ_ONLY) }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols)
        c.addRow(Array<Any?>(cols.size) { i -> when (cols[i]) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null } })
        return c
    }

    override fun getType(uri: Uri): String = kind(uri.lastPathSegment ?: "") ?: "application/json"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
