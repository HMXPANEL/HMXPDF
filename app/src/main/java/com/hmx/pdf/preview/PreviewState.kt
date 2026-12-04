package com.hmx.pdf.preview

import android.graphics.Bitmap

/**
 * Everything the Quick Preview card can show. The loading/ready/problem split mirrors the three
 * honest outcomes: a preview is being prepared, a real page is on screen, or the app says exactly
 * why it cannot draw one and offers Open.
 */
sealed interface PreviewState {
    val name: String?
    val sizeBytes: Long

    data class Loading(
        override val name: String?,
        override val sizeBytes: Long = -1L
    ) : PreviewState

    data class Ready(
        override val name: String,
        override val sizeBytes: Long,
        val kind: PreviewKind,
        val mimeType: String?,
        val bitmap: Bitmap? = null,
        val text: String? = null,
        val textTruncated: Boolean = false,
        val pageCount: Int? = null,
        val imageWidth: Int = 0,
        val imageHeight: Int = 0
    ) : PreviewState

    data class Problem(
        override val name: String,
        override val sizeBytes: Long,
        val kind: PreviewFailureKind,
        /** Diagnostics only; never rendered. */
        val detail: String? = null
    ) : PreviewState
}
