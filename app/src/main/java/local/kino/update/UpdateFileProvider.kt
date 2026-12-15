package local.kino.update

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

/**
 * Минимальный приватный ContentProvider для передачи скачанного APK системному
 * установщику через content:// (без FileProvider из AndroidX).
 */
class UpdateFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = APK_MIME

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("no context")
        if (uri.path != "/$PATH") throw FileNotFoundException("unknown path")
        val file = apkFile(ctx)
        if (!file.exists()) throw FileNotFoundException("update apk missing")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val file = apkFile(ctx)
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        val row = arrayOfNulls<Any>(columns.size)
        for (i in columns.indices) {
            when (columns[i]) {
                OpenableColumns.DISPLAY_NAME -> row[i] = DISPLAY_NAME
                OpenableColumns.SIZE -> row[i] = file.length()
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val PATH = "update.apk"
        const val DISPLAY_NAME = "kino-update.apk"

        fun authority(context: Context): String = context.packageName + ".updates"

        fun uri(context: Context): Uri = Uri.parse("content://${authority(context)}/$PATH")

        fun apkFile(context: Context): File = File(context.cacheDir, "updates/kino-update.apk")
    }
}
