package com.hmx.pdf.preview

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hmx.pdf.imageeditor.engine.ImageIo
import com.hmx.pdf.utils.UniversalDocumentConverter
import com.kyant.pdfcore.model.PdfDocument
import com.kyant.pdfcore.viewer.PdfViewerImpl
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Loads one Quick Preview document off the main thread and keeps the page bitmap alive across
 * configuration changes. Nothing is parsed twice: a re-created Activity calls [load] with the same
 * request and the existing state is reused.
 *
 * Resource discipline:
 *  - the PDF renderer is opened, asked for exactly one page, and closed immediately;
 *  - Office conversion output written by [UniversalDocumentConverter] is deleted after rendering;
 *  - the live bitmap is released in [onCleared], which runs when the preview window really goes.
 */
class QuickPreviewViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Loading(null))
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    private var job: Job? = null
    private var loadedKey: String? = null
    private var lastRequest: PreviewRequest? = null

    fun load(request: PreviewRequest) {
        val key = "${request.uri}|${request.mimeType}|${request.itemCount}"
        if (key == loadedKey) return
        loadedKey = key
        lastRequest = request
        job?.cancel()
        _state.value = PreviewState.Loading(request.nameHint)
        job = viewModelScope.launch(Dispatchers.IO) { runLoad(request, key) }
    }

    fun retry() {
        val request = lastRequest ?: return
        loadedKey = null
        load(request)
    }

    private suspend fun runLoad(request: PreviewRequest, key: String) {
        val app = getApplication<Application>()
        val uri = Uri.parse(request.uri)
        var displayName = PreviewFileNames.sanitize(request.nameHint, "document")
        var displaySize = -1L

        try {
            val identity = queryIdentity(app, uri, request)
            displayName = identity.first
            displaySize = identity.second
            currentCoroutineContext().ensureActive()

            val mime = request.mimeType ?: runCatching { app.contentResolver.getType(uri) }.getOrNull()
            when (PreviewKindResolver.kindOf(displayName, mime)) {
                PreviewKind.PDF -> loadPdf(app, uri, displayName, displaySize, mime)
                PreviewKind.IMAGE -> loadImage(app, uri, displayName, displaySize, mime)
                PreviewKind.TEXT -> loadText(app, uri, displayName, displaySize, mime)
                PreviewKind.OFFICE -> loadOffice(app, uri, displayName, displaySize, mime)
                PreviewKind.UNSUPPORTED ->
                    publishProblem(displayName, displaySize, PreviewFailureKind.UNSUPPORTED, null)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            if (job?.isActive == false) return
            val kind = PreviewErrors.classify(failure)
            Log.w("QuickPreview", "Preview failed for $key (${failure.javaClass.simpleName})", failure)
            publishProblem(displayName, displaySize, kind, failure.message)
        }
    }

    // ── PDF ──────────────────────────────────────────────────────────────────

    private fun loadPdf(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?
    ) {
        val viewer = PdfViewerImpl()
        var document: PdfDocument? = null
        var fallbackCopy: File? = null
        try {
            try {
                document = viewer.open(app, uri)
            } catch (failure: Throwable) {
                // A few providers hand over a non-seekable stream. PdfRenderer needs a seekable
                // descriptor, so stream a private copy and try once more. Password/corrupt/denied
                // failures are final and copying would only waste time and disk.
                val finalFailure = PreviewErrors.classify(failure)
                if (finalFailure == PreviewFailureKind.PASSWORD ||
                    finalFailure == PreviewFailureKind.ACCESS
                ) {
                    throw failure
                }
                // A provider that cannot hand over a seekable descriptor often reports
                // FileNotFoundException even though openInputStream works, so let the bounded
                // fallback copy try; if it also fails, the original failure is rethrown below.
                fallbackCopy = copyToTemp(app, uri, "pdf") ?: throw failure
                document = viewer.open(app, Uri.fromFile(fallbackCopy))
            }

            val opened = document ?: throw IOException("PDF could not be opened")
            val pageCount = opened.pageCount
            val width = thumbnailWidth(viewer, opened)
            val bitmap = viewer.renderPage(
                opened,
                0,
                width
            ) ?: throw IOException("PDF page could not be rendered")

            publishReady(
                PreviewState.Ready(
                    name = name,
                    sizeBytes = size,
                    kind = PreviewKind.PDF,
                    mimeType = mime ?: "application/pdf",
                    bitmap = bitmap,
                    pageCount = pageCount
                )
            )
        } finally {
            document?.let { runCatching { viewer.close(it) } }
            fallbackCopy?.let { runCatching { it.delete() } }
        }
    }

    private fun loadOffice(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?
    ) {
        if (!PreviewLimits.officePreviewAllowed(size)) {
            publishProblem(name, size, PreviewFailureKind.TOO_LARGE, null)
            return
        }

        var officeCopy: File? = null
        try {
            // The converter reads OOXML packages into memory. A known size is already gated above;
            // when the provider hides the size, stream a bounded copy first so a huge file can
            // never be pulled into the heap by the converter.
            val source = if (size >= 0L) {
                uri
            } else {
                officeCopy = copyToTemp(
                    app,
                    uri,
                    PreviewFileNames.extensionOf(name)
                        ?: PreviewShare.extensionFor(mime)
                        ?: "bin",
                    PreviewLimits.MAX_OFFICE_PREVIEW_BYTES
                ) ?: throw IOException("Office source unavailable")
                Uri.fromFile(officeCopy)
            }

            val converted = UniversalDocumentConverter.convertToPdf(app, source)
            val convertedFile = converted.path?.let(::File)
            try {
                val (bitmap, pages) = renderFirstPage(app, converted)
                publishReady(
                    PreviewState.Ready(
                        name = name,
                        sizeBytes = size,
                        kind = PreviewKind.OFFICE,
                        mimeType = mime ?: PreviewFileNames.mimeForName(name, null),
                        bitmap = bitmap,
                        pageCount = pages
                    )
                )
            } finally {
                if (convertedFile != null && ownedByConverter(app, convertedFile)) {
                    runCatching { convertedFile.delete() }
                }
            }
        } finally {
            officeCopy?.let { runCatching { it.delete() } }
        }
    }

    // ── Images ───────────────────────────────────────────────────────────────

    private fun loadImage(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?
    ) {
        val bitmap = ImageIo.decode(
            app,
            uri,
            PreviewLimits.IMAGE_PREVIEW_MAX_DIM,
            PreviewLimits.IMAGE_PREVIEW_MAX_PIXELS
        ) ?: throw IOException("Image could not be decoded")

        publishReady(
            PreviewState.Ready(
                name = name,
                sizeBytes = size,
                kind = PreviewKind.IMAGE,
                mimeType = mime ?: PreviewFileNames.mimeForName(name, null),
                bitmap = bitmap,
                imageWidth = bitmap.width,
                imageHeight = bitmap.height
            )
        )
    }

    // ── Text ─────────────────────────────────────────────────────────────────

    private fun loadText(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?
    ) {
        val peek = readTextPeek(app, uri)
        if (peek.looksBinary) {
            publishProblem(name, size, PreviewFailureKind.UNSUPPORTED, "binary payload")
            return
        }
        publishReady(
            PreviewState.Ready(
                name = name,
                sizeBytes = size,
                kind = PreviewKind.TEXT,
                mimeType = mime ?: PreviewFileNames.mimeForName(name, null),
                text = peek.text,
                textTruncated = peek.truncated
            )
        )
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun renderFirstPage(app: Application, uri: Uri): Pair<Bitmap, Int> {
        val viewer = PdfViewerImpl()
        var document: PdfDocument? = null
        try {
            document = viewer.open(app, uri)
            val opened = document ?: throw IOException("Converted PDF could not be opened")
            val bitmap = viewer.renderPage(
                opened,
                0,
                thumbnailWidth(viewer, opened)
            ) ?: throw IOException("Converted page could not be rendered")
            return bitmap to opened.pageCount
        } finally {
            document?.let { runCatching { viewer.close(it) } }
        }
    }

    /**
     * Keep the first-page bitmap phone-sized. Width alone is not enough: a very tall page (a long
     * poster, a receipt) would otherwise allocate a multi-hundred-megapixel bitmap and fail.
     */
    private fun thumbnailWidth(viewer: PdfViewerImpl, document: PdfDocument): Int {
        val size = runCatching { viewer.pageSize(document, 0) }.getOrNull() ?: return PreviewLimits.PDF_THUMBNAIL_WIDTH_PX
        if (size.width <= 0 || size.height <= 0) return PreviewLimits.PDF_THUMBNAIL_WIDTH_PX
        val heightBound = (PreviewLimits.PDF_THUMBNAIL_MAX_HEIGHT_PX.toLong() * size.width / size.height)
            .toInt()
            .coerceAtLeast(1)
        return minOf(PreviewLimits.PDF_THUMBNAIL_WIDTH_PX, heightBound)
    }

    private fun queryIdentity(
        app: Application,
        uri: Uri,
        request: PreviewRequest
    ): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        runCatching {
            app.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        name = cursor.getString(nameIndex)
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        }
        if (size < 0L) {
            runCatching {
                app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                    if (descriptor.length >= 0L) size = descriptor.length
                }
            }
        }
        if (size < 0L) {
            runCatching {
                app.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    if (descriptor.statSize >= 0L) size = descriptor.statSize
                }
            }
        }
        return PreviewFileNames.sanitize(name ?: request.nameHint, "document") to size
    }

    private fun readTextPeek(app: Application, uri: Uri): TextPeek {
        val input = app.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        input.use { stream ->
            val buffer = ByteArray(PreviewLimits.MAX_TEXT_PREVIEW_BYTES + 1)
            var total = 0
            while (total < buffer.size) {
                val read = stream.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            val bounded = total.coerceAtMost(PreviewLimits.MAX_TEXT_PREVIEW_BYTES)
            val peek = PreviewText.decode(buffer, bounded)
            return if (total > PreviewLimits.MAX_TEXT_PREVIEW_BYTES) {
                peek.copy(truncated = true)
            } else {
                peek
            }
        }
    }

    private fun copyToTemp(
        app: Application,
        uri: Uri,
        extension: String,
        maxBytes: Long = PreviewLimits.MAX_PREVIEW_COPY_BYTES
    ): File? {
        val directory = File(app.cacheDir, "preview").apply { mkdirs() }
        val target = File(directory, "preview_${System.nanoTime()}.$extension")
        return try {
            val input = app.contentResolver.openInputStream(uri) ?: return null
            input.use { source ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            throw PreviewTooLargeException()
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            target.takeIf { it.length() > 0L } ?: run {
                target.delete()
                null
            }
        } catch (failure: Throwable) {
            runCatching { target.delete() }
            // A cancelled load must stay cancelled; a size/OOM condition is an honest problem.
            if (failure is CancellationException) throw failure
            if (failure is PreviewTooLargeException) throw failure
            null
        }
    }

    private fun ownedByConverter(app: Application, file: File): Boolean = runCatching {
        val root = File(app.cacheDir, "converted_pdfs").canonicalPath
        file.canonicalPath.startsWith(root + File.separator)
    }.getOrDefault(false)

    private fun publishReady(next: PreviewState.Ready) {
        // Never recycle the previous bitmap here: a frame that is already being drawn may still
        // reference it. The old state becomes unreachable and is collected; onCleared releases the
        // one the card owns when the window really closes.
        _state.value = next
    }

    private fun publishProblem(
        name: String,
        size: Long,
        kind: PreviewFailureKind,
        detail: String?
    ) {
        _state.value = PreviewState.Problem(name, size, kind, detail)
    }

    override fun onCleared() {
        job?.cancel()
        job = null
        val current = _state.value
        if (current is PreviewState.Ready) {
            current.bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
        super.onCleared()
    }
}
