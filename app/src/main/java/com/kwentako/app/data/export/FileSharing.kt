package com.kwentako.app.data.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate

/** Where exported files live (cache/exports) and how they are handed to other apps. */
object FileSharing {
    const val PDF = "application/pdf"
    const val CSV = "text/csv"
    const val PNG = "image/png"
    const val DB = "application/octet-stream"

    fun authority(context: Context) = "${context.packageName}.fileprovider"

    /** A fresh file in the shareable exports folder. */
    fun exportFile(context: Context, name: String): File =
        File(context.cacheDir, "exports").apply { mkdirs() }.resolve(name).also { it.delete() }

    fun reportName(date: LocalDate, extension: String) = "KwentaKo_Report_$date.$extension"
    fun receiptName(saleId: Long, extension: String) = "KwentaKo_Receipt_$saleId.$extension"
    fun backupName(date: LocalDate) = "KwentaKo_Backup_$date.db"

    /** Opens the share sheet (Messenger, Viber, Gmail, Google Drive, …) for [file]. False if it could not. */
    fun share(context: Context, file: File, mime: String, chooserTitle: String): Boolean {
        val uri = try {
            FileProvider.getUriForFile(context, authority(context), file)
        } catch (_: IllegalArgumentException) {
            return false // file outside the shareable folder; never crash the screen over it
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

/** Short notice when no app could take the file. */
fun shareFailed(context: Context) =
    android.widget.Toast.makeText(context, com.kwentako.app.R.string.msg_share_failed, android.widget.Toast.LENGTH_LONG).show()
