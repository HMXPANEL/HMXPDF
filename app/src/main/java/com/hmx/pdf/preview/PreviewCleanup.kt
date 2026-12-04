package com.hmx.pdf.preview

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

object PreviewTempFiles {

    private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L

    fun isStale(nowMs: Long, modifiedMs: Long, maxAgeMs: Long = ONE_DAY_MS): Boolean =
        modifiedMs <= 0L || (nowMs - modifiedMs) > maxAgeMs

    /** Deletes old preview share copies. Returns how many directories/files were removed. */
    fun deleteStale(
        directory: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = ONE_DAY_MS
    ): Int {
        val children = directory.listFiles() ?: return 0
        var removed = 0
        for (child in children) {
            if (isStale(nowMs, child.lastModified(), maxAgeMs)) {
                val ok = runCatching { if (child.isDirectory) child.deleteRecursively() else child.delete() }
                    .getOrDefault(false)
                if (ok) removed++
            }
        }
        return removed
    }
}

/**
 * Copies a document into the app's FileProvider `shared/` area so Share / Open with always have a
 * grantable URI, even when the original came from a provider that only granted this app temporary
 * access (URI grants are not transitive). The copy is streamed, never held in memory.
 */
object PreviewShare {

    private const val BUFFER_BYTES = 64 * 1024
    private const val MAX_COPY_BYTES = 512L * 1024L * 1024L

    /**
     * @return the cached file, or null when the source cannot be read or is unreasonably large.
     * The caller converts it to a FileProvider URI.
     */
    fun copyToCache(
        cacheDir: File,
        source: InputStream,
        displayName: String
    ): File? {
        val root = File(cacheDir, "shared/preview").apply { mkdirs() }
        PreviewTempFiles.deleteStale(root)
        // NanoTime keeps two copies of the same name in the same millisecond apart.
        val session = File(root, "${System.currentTimeMillis()}_${System.nanoTime()}").apply { mkdirs() }
        val safeName = PreviewFileNames.sanitize(displayName, "document")
        val target = File(session, safeName)
        var total = 0L
        return try {
            source.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_COPY_BYTES) throw IllegalStateException("Preview copy too large")
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (target.length() > 0L) {
                target
            } else {
                runCatching { session.deleteRecursively() }
                null
            }
        } catch (t: Throwable) {
            runCatching { session.deleteRecursively() }
            null
        }
    }

    fun extensionFor(mimeType: String?): String? = when {
        mimeType == null -> null
        mimeType.equals("application/pdf", ignoreCase = true) -> "pdf"
        mimeType.contains("wordprocessingml", ignoreCase = true) -> "docx"
        mimeType.equals("application/msword", ignoreCase = true) -> "doc"
        mimeType.contains("spreadsheetml", ignoreCase = true) -> "xlsx"
        mimeType.equals("application/vnd.ms-excel", ignoreCase = true) -> "xls"
        mimeType.contains("presentationml", ignoreCase = true) -> "pptx"
        mimeType.equals("application/vnd.ms-powerpoint", ignoreCase = true) -> "ppt"
        mimeType.equals("application/vnd.oasis.opendocument.text", ignoreCase = true) -> "odt"
        mimeType.equals("application/vnd.oasis.opendocument.spreadsheet", ignoreCase = true) -> "ods"
        mimeType.equals("application/vnd.oasis.opendocument.presentation", ignoreCase = true) -> "odp"
        mimeType.equals("application/rtf", ignoreCase = true) || mimeType == "text/rtf" -> "rtf"
        mimeType.equals("text/plain", ignoreCase = true) -> "txt"
        mimeType.equals("text/csv", ignoreCase = true) -> "csv"
        mimeType.equals("text/markdown", ignoreCase = true) || mimeType == "text/x-markdown" -> "md"
        mimeType.startsWith("image/", ignoreCase = true) -> mimeType.substringAfter('/').lowercase(Locale.US)
        mimeType.startsWith("text/", ignoreCase = true) -> mimeType.substringAfter('/').lowercase(Locale.US)
        else -> null
    }
}
