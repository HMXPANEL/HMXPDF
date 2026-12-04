package com.hmx.pdf.preview

import com.hmx.pdf.utils.DocKind
import com.hmx.pdf.utils.docKindOf
import java.util.Locale

/**
 * A document another app handed to HMXPDF, normalised before anything Android-specific happens.
 *
 * Kept as plain strings so intent parsing, name sanitising and error mapping can be unit-tested on
 * the JVM (this project's unit tests run without Robolectric).
 */
data class PreviewRequest(
    /** The original `content://` or `file://` address, kept verbatim. */
    val uri: String,
    val mimeType: String?,
    /** A best-effort name from the URI itself. The provider's DISPLAY_NAME wins when available. */
    val nameHint: String?,
    val sourceAction: String?,
    /** 1 for VIEW/SEND; the number of streams for SEND_MULTIPLE. */
    val itemCount: Int = 1
)

enum class PreviewRejection { NO_URI, EMPTY_URI, UNSUPPORTED_SCHEME }

sealed interface PreviewIntentResult {
    data class Accepted(val request: PreviewRequest) : PreviewIntentResult
    data class Rejected(val reason: PreviewRejection) : PreviewIntentResult
}

/** What the card can actually draw. Anything else is an honest "preview not available" card. */
enum class PreviewKind { PDF, IMAGE, TEXT, OFFICE, UNSUPPORTED }

object PreviewKindResolver {
    private val imageExtensions = arrayOf(
        ".png", ".jpg", ".jpeg", ".webp", ".bmp", ".gif", ".heic"
    )
    private val textExtensions = arrayOf(".txt", ".csv", ".md", ".log")

    /**
     * Formats the built-in converter renders, plus the ODF/legacy formats the optional Office
     * engine can convert. When the engine is absent those still resolve to OFFICE and then fail
     * honestly (UnsupportedDocumentException → "Preview not available"), never as fake text.
     */
    private val officeExtensions = arrayOf(
        ".docx", ".docm", ".dotx", ".dotm", ".doc", ".dot",
        ".odt", ".ott", ".rtf",
        ".xlsx", ".xlsm", ".xlsb", ".xltx", ".xltm", ".xls", ".xlt",
        ".ods", ".ots",
        ".pptx", ".pptm", ".ppsx", ".ppsm", ".potx", ".potm", ".ppt", ".pps", ".pot",
        ".odp", ".otp"
    )

    private fun isOfficeMime(mime: String): Boolean =
        mime == "application/rtf" ||
            mime == "application/msword" ||
            mime == "application/vnd.ms-excel" ||
            mime == "application/vnd.ms-powerpoint" ||
            mime.contains("wordprocessingml") ||
            mime.contains("spreadsheetml") ||
            mime.contains("presentationml") ||
            mime.contains("opendocument.text") ||
            mime.contains("opendocument.spreadsheet") ||
            mime.contains("opendocument.presentation")

    fun kindOf(name: String?, mimeType: String?): PreviewKind {
        val n = (name ?: "").lowercase(Locale.US).trim()
        val m = (mimeType ?: "").lowercase(Locale.US).trim()
        if (n.endsWith(".pdf") || m == "application/pdf") return PreviewKind.PDF
        if (imageExtensions.any { n.endsWith(it) } || m.startsWith("image/")) return PreviewKind.IMAGE
        if (officeExtensions.any { n.endsWith(it) } || isOfficeMime(m)) return PreviewKind.OFFICE
        if (textExtensions.any { n.endsWith(it) } || m.startsWith("text/")) return PreviewKind.TEXT
        return when (docKindOf(name, mimeType)) {
            DocKind.Pdf -> PreviewKind.PDF
            DocKind.Image -> PreviewKind.IMAGE
            DocKind.Word, DocKind.Excel, DocKind.Ppt -> PreviewKind.OFFICE
            DocKind.Other -> PreviewKind.UNSUPPORTED
        }
    }
}

object PreviewLimits {
    /** Long file names are clamped rather than rejected. */
    const val MAX_NAME_CHARS = 120

    /**
     * Office previews go through [com.hmx.pdf.utils.UniversalDocumentConverter], whose OOXML path
     * holds the package bytes in memory. A quick preview must never be the reason a phone runs out
     * of heap, so bigger sources are sent straight to the full viewer (which has the same gate but
     * can also use the optional Office engine).
     */
    const val MAX_OFFICE_PREVIEW_BYTES = 24L * 1024L * 1024L

    /** Bounded plain-text peek. The rest of the file is never read into memory. */
    const val MAX_TEXT_PREVIEW_BYTES = 256 * 1024

    /** One page, rendered at a phone-friendly width; the viewer handles full-resolution zoom. */
    const val PDF_THUMBNAIL_WIDTH_PX = 1200

    /** Also bound the height so an unusually tall page cannot allocate a giant bitmap. */
    const val PDF_THUMBNAIL_MAX_HEIGHT_PX = 2400

    /** Image previews reuse the image editor's bounded decoder. */
    const val IMAGE_PREVIEW_MAX_DIM = 2048
    const val IMAGE_PREVIEW_MAX_PIXELS = 4_000_000L

    /**
     * The fallback copy for a provider that cannot hand over a seekable descriptor. Streaming to
     * disk is safe for large documents, but a preview is not worth unbounded temp storage.
     */
    const val MAX_PREVIEW_COPY_BYTES = 256L * 1024L * 1024L

    fun officePreviewAllowed(sizeBytes: Long): Boolean =
        sizeBytes <= 0L || sizeBytes <= MAX_OFFICE_PREVIEW_BYTES
}

/** Human-readable size for the card's meta line. `null` when the provider did not report one. */
fun formatPreviewSize(sizeBytes: Long): String? {
    if (sizeBytes < 0L) return null
    if (sizeBytes < 1024L) return "$sizeBytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = sizeBytes.toDouble() / 1024.0
    var unit = units[0]
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
        unit = units[index]
    }
    val pattern = if (value >= 10.0) "%.0f %s" else "%.1f %s"
    return String.format(Locale.US, pattern, value, unit)
}

object PreviewDrag {
    const val CLOSE_THRESHOLD_DP = 110f
    const val OPEN_THRESHOLD_DP = 88f
    const val FLING_VELOCITY_PX_S = 1800f

    /**
     * Decide what a header drag means. Down closes, up opens; a short but fast flick counts too.
     * Distances are converted through [density] so the thresholds mean the same on every screen.
     */
    fun outcome(offsetPx: Float, density: Float, velocityY: Float = 0f): PreviewDragOutcome {
        if (density <= 0f) return PreviewDragOutcome.NONE
        val offsetDp = offsetPx / density
        if (offsetDp >= CLOSE_THRESHOLD_DP || velocityY >= FLING_VELOCITY_PX_S) {
            return PreviewDragOutcome.CLOSE
        }
        if (offsetDp <= -OPEN_THRESHOLD_DP || velocityY <= -FLING_VELOCITY_PX_S) {
            return PreviewDragOutcome.OPEN
        }
        return PreviewDragOutcome.NONE
    }
}

enum class PreviewDragOutcome { NONE, CLOSE, OPEN }

enum class PreviewFailureKind { PASSWORD, ACCESS, CORRUPT, TOO_LARGE, UNSUPPORTED, OTHER }

/** A fallback copy exceeded [PreviewLimits.MAX_PREVIEW_COPY_BYTES]; treated as TOO_LARGE. */
class PreviewTooLargeException : java.io.IOException("Preview copy exceeds the size limit")

/**
 * Translate a reader/renderer failure into the card's honest state. Kept as plain strings so the
 * mapping is testable without constructing Android exceptions.
 */
object PreviewErrors {
    fun classify(throwable: Throwable): PreviewFailureKind =
        classify(throwable.javaClass.name, throwable.message)

    fun classify(className: String, message: String?): PreviewFailureKind {
        val type = className.lowercase(Locale.US)
        val text = (message ?: "").lowercase(Locale.US)
        if (type.contains("unsupporteddocumentexception")) return PreviewFailureKind.UNSUPPORTED
        if (type.contains("outofmemoryerror") || type.contains("previewtoolargeexception")) {
            return PreviewFailureKind.TOO_LARGE
        }
        if (text.contains("password") || text.contains("encrypted")) return PreviewFailureKind.PASSWORD
        if (type.contains("securityexception") ||
            type.contains("permissiondenied") ||
            type.contains("filenotfoundexception") ||
            text.contains("permission") ||
            text.contains("denied") ||
            text.contains("no such file") ||
            text.contains("cannot open file")
        ) {
            return PreviewFailureKind.ACCESS
        }
        if (type.contains("ioexception") ||
            type.contains("pdfrenderer") ||
            type.contains("illegalargumentexception") ||
            text.contains("not a pdf") ||
            text.contains("corrupt") ||
            text.contains("invalid") ||
            text.contains("malformed") ||
            text.contains("format")
        ) {
            return PreviewFailureKind.CORRUPT
        }
        return PreviewFailureKind.OTHER
    }
}

/**
 * Pure helper for the "Quick Preview" setting. `null` means the user never chose, in which case
 * previews are on; an explicit `false` is respected.
 */
object PreviewSetting {
    fun enabledOrDefault(stored: Boolean?, default: Boolean = true): Boolean = stored ?: default
}

/** Plain-text peek result: bounded by construction. */
data class TextPeek(val text: String, val truncated: Boolean, val looksBinary: Boolean)

object PreviewText {
    /** Characters rendered in the card. The peek may read more, but never everything. */
    const val MAX_RENDER_CHARS = 20_000

    /**
     * A cheap binary sniff: a NUL byte, or a high share of control bytes, means this is not text.
     * Avoids showing a decompressed image/PDF as mojibake.
     */
    fun isProbablyBinary(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length <= 0) return false
        var control = 0
        var nul = 0
        for (index in 0 until length) {
            val value = bytes[index].toInt() and 0xFF
            if (value == 0) {
                nul++
            } else if (value < 0x09 || value in 0x0E..0x1F) {
                control++
            }
        }
        return nul > 0 || control * 100 / length > 5
    }

    fun decode(bytes: ByteArray, length: Int): TextPeek {
        val bounded = length.coerceIn(0, bytes.size)
        val all = String(bytes, 0, bounded, Charsets.UTF_8)
        val shown = if (all.length > MAX_RENDER_CHARS) all.substring(0, MAX_RENDER_CHARS) else all
        return TextPeek(
            text = shown,
            truncated = shown.length < all.length || bounded < bytes.size,
            looksBinary = isProbablyBinary(bytes, bounded)
        )
    }
}
