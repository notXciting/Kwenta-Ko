package com.kwentako.app.util

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies picked receipt photos into app storage (files/receipts) so they survive even if the
 * original is deleted from the gallery, and are included in app backups.
 */
@Singleton
class ReceiptStorage @Inject constructor(@ApplicationContext private val context: Context) {
    /** @return a file:// URI string of the copy, or null if the photo could not be read. */
    suspend fun save(source: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "receipts").apply { mkdirs() }
            val file = File(dir, "${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(source)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                ?: return@runCatching null
            Uri.fromFile(file).toString()
        }.getOrNull()
    }
}
