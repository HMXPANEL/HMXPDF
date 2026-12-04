package com.hmx.pdf.preview

import android.content.Intent
import java.util.Locale

/**
 * Reads the document address out of a VIEW / SEND / SEND_MULTIPLE intent without touching the
 * provider. Everything here works on strings, so it can be tested on the JVM.
 *
 * Only `content://` and `file://` are accepted. The app deliberately does not preview `http(s)` or
 * any other scheme: a file the user did not hand over is not a document to open.
 */
object PreviewIntentParser {

    fun parse(
        action: String?,
        data: String?,
        stream: String?,
        streams: List<String>?,
        mimeType: String?
    ): PreviewIntentResult {
        val raw = when (action) {
            Intent.ACTION_VIEW -> data
            // Some callers put the address in `data` even for SEND; accept either.
            Intent.ACTION_SEND -> stream ?: data
            Intent.ACTION_SEND_MULTIPLE -> streams?.firstOrNull { it.isNotBlank() } ?: data
            else -> data
        }?.trim()

        if (raw == null) return PreviewIntentResult.Rejected(PreviewRejection.NO_URI)
        if (raw.isEmpty()) return PreviewIntentResult.Rejected(PreviewRejection.EMPTY_URI)

        val scheme = PreviewUri.schemeOf(raw)
        if (!PreviewUri.isDocumentScheme(scheme)) {
            return PreviewIntentResult.Rejected(PreviewRejection.UNSUPPORTED_SCHEME)
        }

        val count = if (action == Intent.ACTION_SEND_MULTIPLE) {
            streams?.count { it.isNotBlank() }?.coerceAtLeast(1) ?: 1
        } else {
            1
        }

        return PreviewIntentResult.Accepted(
            PreviewRequest(
                uri = raw,
                mimeType = mimeType?.trim()?.takeIf {
                    it.isNotEmpty() &&
                        it != "*/*" &&
                        // A generic type says nothing about the file; the resolved display name is
                        // a better source and the full viewer should not reject the hand-off over it.
                        !it.equals("application/octet-stream", ignoreCase = true)
                },
                nameHint = PreviewUri.nameHint(raw),
                sourceAction = action,
                itemCount = count
            )
        )
    }
}

object PreviewUri {

    /** Scheme without allocating a [android.net.Uri]; rejects malformed prefixes. */
    fun schemeOf(raw: String): String? {
        val colon = raw.indexOf(':')
        if (colon <= 0) return null
        val scheme = raw.substring(0, colon).lowercase(Locale.US)
        if (scheme.isEmpty()) return null
        val valid = scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }
        return scheme.takeIf { valid && it.first().isLetter() }
    }

    fun isDocumentScheme(scheme: String?): Boolean =
        scheme == "content" || scheme == "file"

    /**
     * A file URI carries its name in the path; a content URI's last segment is an opaque provider
     * id, so it is deliberately not used as a user-facing name.
     */
    fun nameHint(raw: String): String? {
        if (schemeOf(raw) != "file") return null
        val path = raw.substringAfter("://", "")
            .substringBefore('?')
            .substringBefore('#')
        val last = decodeComponent(path.substringAfterLast('/', ""))
        return last.takeIf { it.isNotBlank() && !it.contains(':') }
    }

    /**
     * Percent-decode a path component without treating `+` as a space (which [URLDecoder] does by
     * default but is wrong for file paths). Falls back to the raw text on malformed escapes.
     */
    fun decodeComponent(raw: String): String = runCatching {
        java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(raw)

    fun extensionOf(name: String?): String? {
        val n = name?.trim() ?: return null
        val dot = n.lastIndexOf('.')
        // A leading dot means a hidden name with no extension, not a real suffix.
        if (dot <= 0 || dot == n.lastIndex) return null
        val ext = n.substring(dot + 1).lowercase(Locale.US)
        return ext.takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) }
    }
}
