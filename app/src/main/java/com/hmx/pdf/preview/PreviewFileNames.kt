package com.hmx.pdf.preview

import java.util.Locale

/**
 * Safe file names for the preview's share copy and "Save to Downloads". A provider can hand over
 * any DISPLAY_NAME — path separators, control characters, a name that is only dots, a reserved
 * Windows device name — and none of that may escape the destination directory or overwrite a file.
 */
object PreviewFileNames {

    private val illegal = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    private val reservedWindowsNames = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    private val mimeByExtension = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odt" to "application/vnd.oasis.opendocument.text",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation",
        "rtf" to "application/rtf",
        "txt" to "text/plain",
        "csv" to "text/csv",
        "md" to "text/markdown",
        "log" to "text/plain",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "gif" to "image/gif",
        "heic" to "image/heic"
    )

    fun sanitize(raw: String?, fallback: String = "document"): String {
        val leaf = (raw ?: "")
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(illegal, "_")
            .trim()
            .trimEnd('.', ' ', '\t', '\n', '\r')
        if (leaf.isEmpty() || leaf == "." || leaf == "..") return fallback

        val dot = leaf.lastIndexOf('.')
        val rawBase = if (dot > 0) leaf.substring(0, dot) else leaf
        val rawExtension = if (dot > 0) leaf.substring(dot) else ""

        var base = rawBase.trim().ifBlank { fallback }
        if (base.uppercase(Locale.US) in reservedWindowsNames) base = "_$base"
        val extension = rawExtension.take(10)

        return if (base.length + extension.length <= PreviewLimits.MAX_NAME_CHARS) {
            base + extension
        } else {
            base.take((PreviewLimits.MAX_NAME_CHARS - extension.length).coerceAtLeast(1)) + extension
        }
    }

    fun extensionOf(name: String?): String? = PreviewUri.extensionOf(name)

    fun mimeForExtension(extension: String?): String? =
        extension?.lowercase(Locale.US)?.let(mimeByExtension::get)

    fun mimeForName(name: String?, fallback: String?): String? =
        mimeForExtension(extensionOf(name)) ?: fallback

    /** Adds [extension] when the sanitised name has none, so a share copy is still openable. */
    fun withExtension(name: String, extension: String?): String {
        val cleanExtension = extension?.trim()?.trimStart('.')?.lowercase(Locale.US)
            ?.takeIf { it.isNotEmpty() && it.length <= 8 && it.all(Char::isLetterOrDigit) }
            ?: return name
        return if (extensionOf(name) == null) "$name.$cleanExtension" else name
    }

    /**
     * `report.pdf` → `report (1).pdf`, then `report (2).pdf`, case-insensitively. Used by the
     * pre-Android-10 Downloads path; MediaStore already never overwrites.
     */
    fun unique(name: String, existing: Set<String>): String {
        val taken = existing.mapTo(HashSet()) { it.lowercase(Locale.US) }
        if (name.lowercase(Locale.US) !in taken) return name

        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$extension"
            if (candidate.lowercase(Locale.US) !in taken) return candidate
            index++
        }
    }
}
