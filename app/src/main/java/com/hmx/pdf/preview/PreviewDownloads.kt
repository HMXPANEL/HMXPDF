package com.hmx.pdf.preview

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.hmx.pdf.data.repository.SaveLocationManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * "Save to Downloads" without ever touching the original: the document is streamed into a new
 * entry under `Downloads/HMXPDF`, using MediaStore on Android 10+ (no permission) and the public
 * Downloads directory on 7–9 (the caller has already obtained WRITE_EXTERNAL_STORAGE).
 *
 * Duplicate names never overwrite: MediaStore creates a new row, and the legacy path asks for a
 * `name (n).ext` before writing.
 */
object PreviewDownloads {

    private const val BUFFER_BYTES = 64 * 1024

    fun save(
        context: Context,
        source: Uri,
        displayName: String,
        mimeType: String?
    ): Boolean {
        val mime = mimeType
            ?: runCatching { context.contentResolver.getType(source) }.getOrNull()
            ?: PreviewFileNames.mimeForName(displayName, null)
            ?: "application/octet-stream"
        val extension = PreviewShare.extensionFor(mime)
            ?: PreviewFileNames.extensionOf(displayName)
        val name = PreviewFileNames.withExtension(
            PreviewFileNames.sanitize(displayName, "document"),
            extension
        )
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveModern(context, source, name, mime)
            } else {
                saveLegacy(context, source, name)
            }
        }.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveModern(
        context: Context,
        source: Uri,
        name: String,
        mime: String
    ): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                SaveLocationManager.defaultDownloadRelativePath()
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val target = context.contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            values
        ) ?: return false

        return try {
            val input = context.contentResolver.openInputStream(source)
                ?: throw IOException("Source unavailable")
            input.use { sourceStream ->
                val output = context.contentResolver.openOutputStream(target)
                    ?: throw IOException("Destination unavailable")
                output.use { destination -> sourceStream.copyTo(destination, BUFFER_BYTES) }
            }
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(target, ready, null, null)
            true
        } catch (failure: Throwable) {
            runCatching { context.contentResolver.delete(target, null, null) }
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, source: Uri, name: String): Boolean {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return false
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directory = File(root, SaveLocationManager.DEFAULT_EXPORT_FOLDER)
        if (!directory.exists() && !directory.mkdirs()) return false

        val existing = directory.list()?.toSet().orEmpty()
        val unique = PreviewFileNames.unique(name, existing)
        val target = File(directory, unique)
        val partial = File(directory, ".$unique.part")
        return try {
            val input = context.contentResolver.openInputStream(source)
                ?: throw IOException("Source unavailable")
            input.use { sourceStream ->
                FileOutputStream(partial).use { output ->
                    sourceStream.copyTo(output, BUFFER_BYTES)
                    output.fd.sync()
                }
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = false)
                partial.delete()
            }
            target.length() > 0L
        } catch (failure: Throwable) {
            runCatching { partial.delete() }
            false
        }
    }

    fun directoryLabel(): String = "${Environment.DIRECTORY_DOWNLOADS}/${SaveLocationManager.DEFAULT_EXPORT_FOLDER}"
}
