package com.hmx.pdf.preview

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for everything Quick Preview decides before or without touching Android: intent
 * parsing, kind/MIME resolution, safe names, size formatting, drag thresholds, failure mapping,
 * bounded text peeking, temp cleanup and resource release. The Activity, ViewModel and Compose
 * card are exercised by the project's compile/lint gates and by manual device checks (documented
 * in docs/QUICK_PREVIEW_TEST_REPORT.md).
 */
class PreviewContractTest {

    // ── Intent parsing ────────────────────────────────────────────────────────

    @Test fun viewContentUriIsAcceptedVerbatim() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.VIEW",
            data = "content://com.example.provider/document/42",
            stream = null,
            streams = null,
            mimeType = "application/pdf"
        )
        val request = (result as PreviewIntentResult.Accepted).request
        assertEquals("content://com.example.provider/document/42", request.uri)
        assertEquals("application/pdf", request.mimeType)
        assertNull(request.nameHint)
        assertEquals(1, request.itemCount)
    }

    @Test fun fileUriProvidesADecodedNameHint() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.VIEW",
            data = "file:///storage/emulated/0/Download/My%20Report.pdf",
            stream = null,
            streams = null,
            mimeType = null
        )
        val request = (result as PreviewIntentResult.Accepted).request
        assertEquals("My Report.pdf", request.nameHint)
    }

    @Test fun sendUsesTheStreamExtra() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.SEND",
            data = null,
            stream = "content://share/123",
            streams = null,
            mimeType = "application/pdf"
        )
        assertEquals("content://share/123", (result as PreviewIntentResult.Accepted).request.uri)
    }

    @Test fun sendFallsBackToDataWhenTheCallerPutItThere() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.SEND",
            data = "content://share/legacy",
            stream = null,
            streams = null,
            mimeType = null
        )
        assertEquals("content://share/legacy", (result as PreviewIntentResult.Accepted).request.uri)
    }

    @Test fun sendMultipleTakesTheFirstStreamAndCountsThem() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.SEND_MULTIPLE",
            data = null,
            stream = null,
            streams = listOf("content://share/1", "", "content://share/2"),
            mimeType = "image/png"
        )
        val request = (result as PreviewIntentResult.Accepted).request
        assertEquals("content://share/1", request.uri)
        assertEquals(2, request.itemCount)
    }

    @Test fun missingBlankAndForeignSchemesAreRejected() {
        assertEquals(
            PreviewRejection.NO_URI,
            (PreviewIntentParser.parse("android.intent.action.VIEW", null, null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
        assertEquals(
            PreviewRejection.EMPTY_URI,
            (PreviewIntentParser.parse("android.intent.action.VIEW", "   ", null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
        assertEquals(
            PreviewRejection.UNSUPPORTED_SCHEME,
            (PreviewIntentParser.parse("android.intent.action.VIEW", "https://example.com/a.pdf", null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
        assertEquals(
            PreviewRejection.UNSUPPORTED_SCHEME,
            (PreviewIntentParser.parse("android.intent.action.VIEW", "javascript:alert(1)", null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
    }

    @Test fun genericMimeIsDropped() {
        val request = (PreviewIntentParser.parse(
            "android.intent.action.VIEW",
            "content://x/1",
            null,
            null,
            "*/*"
        ) as PreviewIntentResult.Accepted).request
        assertNull(request.mimeType)
    }

    @Test fun schemeParsingRejectsMalformedPrefixes() {
        assertEquals("content", PreviewUri.schemeOf("content://a/b"))
        assertEquals("file", PreviewUri.schemeOf("file:///a"))
        assertEquals("hmxpdf", PreviewUri.schemeOf("HMXPDF://open"))
        assertNull(PreviewUri.schemeOf("no-colon"))
        assertNull(PreviewUri.schemeOf(":leading"))
        assertNull(PreviewUri.schemeOf("1abc://x"))
        assertTrue(PreviewUri.isDocumentScheme("content"))
        assertTrue(PreviewUri.isDocumentScheme("file"))
        assertFalse(PreviewUri.isDocumentScheme("http"))
        assertFalse(PreviewUri.isDocumentScheme(null))
    }

    @Test fun extensionParsingIsConservative() {
        assertEquals("pdf", PreviewUri.extensionOf("Report.PDF"))
        assertEquals("docx", PreviewUri.extensionOf("a.b.docx"))
        assertNull(PreviewUri.extensionOf("no-extension"))
        assertNull(PreviewUri.extensionOf("trailing."))
        assertNull(PreviewUri.extensionOf(".hidden"))
    }

    // ── Kind / MIME resolution ────────────────────────────────────────────────

    @Test fun kindResolutionCoversTheSupportedFamilies() {
        assertEquals(PreviewKind.PDF, PreviewKindResolver.kindOf("a.pdf", "application/pdf"))
        assertEquals(PreviewKind.PDF, PreviewKindResolver.kindOf(null, "application/pdf"))
        assertEquals(PreviewKind.IMAGE, PreviewKindResolver.kindOf("a.jpg", null))
        assertEquals(PreviewKind.IMAGE, PreviewKindResolver.kindOf(null, "image/webp"))
        assertEquals(PreviewKind.TEXT, PreviewKindResolver.kindOf("notes.txt", null))
        assertEquals(PreviewKind.TEXT, PreviewKindResolver.kindOf("data.csv", "text/csv"))
        assertEquals(PreviewKind.TEXT, PreviewKindResolver.kindOf("readme.md", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.docx", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.xlsx", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.pptx", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.odt", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.rtf", null))
        // ODF/legacy formats can work through the optional Office engine; when it is absent they
        // fail honestly instead of being advertised as text.
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.ods", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.odp", null))
        assertEquals(PreviewKind.UNSUPPORTED, PreviewKindResolver.kindOf("archive.zip", "application/zip"))
        assertEquals(PreviewKind.UNSUPPORTED, PreviewKindResolver.kindOf(null, null))
    }

    @Test fun officePreviewIsGatedBySize() {
        assertTrue(PreviewLimits.officePreviewAllowed(0L))
        assertTrue(PreviewLimits.officePreviewAllowed(-1L))
        assertTrue(PreviewLimits.officePreviewAllowed(PreviewLimits.MAX_OFFICE_PREVIEW_BYTES))
        assertFalse(PreviewLimits.officePreviewAllowed(PreviewLimits.MAX_OFFICE_PREVIEW_BYTES + 1))
    }

    @Test fun sizeFormattingIsReadableAndHonest() {
        assertNull(formatPreviewSize(-1L))
        assertEquals("0 B", formatPreviewSize(0L))
        assertEquals("512 B", formatPreviewSize(512L))
        assertEquals("1.0 KB", formatPreviewSize(1024L))
        assertEquals("1.5 KB", formatPreviewSize(1536L))
        assertEquals("10 KB", formatPreviewSize(10L * 1024L))
        assertEquals("1.0 MB", formatPreviewSize(1024L * 1024L))
        assertEquals("2.5 GB", formatPreviewSize((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    // ── Names / MIME ──────────────────────────────────────────────────────────

    @Test fun sanitizeStripsPathsControlCharactersAndReservedNames() {
        assertEquals("evil.pdf", PreviewFileNames.sanitize("../../evil.pdf"))
        assertEquals("evil.pdf", PreviewFileNames.sanitize("C:\\temp\\evil.pdf"))
        assertEquals("a_b.pdf", PreviewFileNames.sanitize("a:b.pdf"))
        assertEquals("a_b.pdf", PreviewFileNames.sanitize("a\u0000b.pdf"))
        assertEquals("_CON", PreviewFileNames.sanitize("CON"))
        assertEquals("document", PreviewFileNames.sanitize("   "))
        assertEquals("document", PreviewFileNames.sanitize(".."))
        assertEquals("document", PreviewFileNames.sanitize(null))
        assertFalse(PreviewFileNames.sanitize("a/b/c").contains('/'))
    }

    @Test fun longNamesAreClampedButKeepTheirExtension() {
        val name = "x".repeat(300) + ".pdf"
        val sanitized = PreviewFileNames.sanitize(name)
        assertEquals(PreviewLimits.MAX_NAME_CHARS, sanitized.length)
        assertTrue(sanitized.endsWith(".pdf"))
    }

    @Test fun duplicateNamesAlwaysGetANewSuffix() {
        assertEquals("a (1).pdf", PreviewFileNames.unique("a.pdf", setOf("A.PDF")))
        assertEquals("a (2).pdf", PreviewFileNames.unique("a.pdf", setOf("a.pdf", "a (1).pdf")))
        assertEquals("fresh.pdf", PreviewFileNames.unique("fresh.pdf", emptySet()))
    }

    @Test fun extensionAndMimeHelpersAgree() {
        assertEquals("pdf", PreviewFileNames.extensionOf("A.PDF"))
        assertEquals("application/pdf", PreviewFileNames.mimeForExtension("PDF"))
        assertEquals("image/jpeg", PreviewFileNames.mimeForName("photo.JPG", null))
        assertEquals("application/pdf", PreviewFileNames.mimeForName("x.bin", "application/pdf"))
        assertNull(PreviewFileNames.mimeForExtension("nope"))
        assertEquals("report.pdf", PreviewFileNames.withExtension("report", "pdf"))
        assertEquals("report.pdf", PreviewFileNames.withExtension("report.pdf", "pdf"))
        assertEquals("report", PreviewFileNames.withExtension("report", null))
    }

    // ── Gestures / failures / settings ────────────────────────────────────────

    @Test fun dragOutcomeUsesDensityAwareThresholds() {
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(0f, 2f))
        assertEquals(PreviewDragOutcome.CLOSE, PreviewDrag.outcome(220f, 2f))
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(219f, 2f))
        assertEquals(PreviewDragOutcome.OPEN, PreviewDrag.outcome(-176f, 2f))
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(-175f, 2f))
        assertEquals(PreviewDragOutcome.CLOSE, PreviewDrag.outcome(0f, 2f, velocityY = 2000f))
        assertEquals(PreviewDragOutcome.OPEN, PreviewDrag.outcome(0f, 2f, velocityY = -2000f))
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(500f, 0f))
    }

    @Test fun failuresMapToHonestStates() {
        assertEquals(PreviewFailureKind.ACCESS, PreviewErrors.classify(SecurityException("denied")))
        assertEquals(PreviewFailureKind.PASSWORD, PreviewErrors.classify(Exception("Password required")))
        assertEquals(PreviewFailureKind.PASSWORD, PreviewErrors.classify(Exception("encrypted document")))
        assertEquals(PreviewFailureKind.CORRUPT, PreviewErrors.classify(IOException("not a pdf")))
        assertEquals(PreviewFailureKind.CORRUPT, PreviewErrors.classify(IllegalArgumentException("corrupt")))
        assertEquals(
            PreviewFailureKind.UNSUPPORTED,
            PreviewErrors.classify("com.hmx.pdf.utils.UniversalDocumentConverter\$UnsupportedDocumentException", "zip")
        )
        assertEquals(PreviewFailureKind.TOO_LARGE, PreviewErrors.classify(OutOfMemoryError()))
        assertEquals(PreviewFailureKind.TOO_LARGE, PreviewErrors.classify(PreviewTooLargeException()))
        assertEquals(PreviewFailureKind.OTHER, PreviewErrors.classify(RuntimeException("boom")))
    }

    @Test fun settingDefaultsToEnabledOnlyWhenNeverChosen() {
        assertTrue(PreviewSetting.enabledOrDefault(null))
        assertTrue(PreviewSetting.enabledOrDefault(null, default = true))
        assertFalse(PreviewSetting.enabledOrDefault(null, default = false))
        assertFalse(PreviewSetting.enabledOrDefault(false))
        assertTrue(PreviewSetting.enabledOrDefault(true))
    }

    // ── Bounded text ──────────────────────────────────────────────────────────

    @Test fun binarySniffRejectsNulAndControlHeavyPayloads() {
        assertTrue(PreviewText.isProbablyBinary(byteArrayOf(0, 1, 2, 3)))
        assertFalse(PreviewText.isProbablyBinary("hello world".toByteArray()))
        assertFalse(PreviewText.isProbablyBinary(ByteArray(0)))
        assertTrue(PreviewText.isProbablyBinary(ByteArray(100) { 0x01 }))
    }

    @Test fun textPeekIsBoundedAndFlagsTruncation() {
        val short = PreviewText.decode("hello".toByteArray(), 5)
        assertEquals("hello", short.text)
        assertFalse(short.truncated)
        assertFalse(short.looksBinary)

        val partial = PreviewText.decode("hello world".toByteArray(), 5)
        assertEquals("hello", partial.text)
        assertTrue(partial.truncated)

        val long = "a".repeat(PreviewText.MAX_RENDER_CHARS + 500)
        val clipped = PreviewText.decode(long.toByteArray(), long.length)
        assertEquals(PreviewText.MAX_RENDER_CHARS, clipped.text.length)
        assertTrue(clipped.truncated)
    }

    // ── Temp files / cleanup ──────────────────────────────────────────────────

    @Test fun stalenessCoversUnknownAndOldFiles() {
        val day = 24L * 60L * 60L * 1000L
        assertTrue(PreviewTempFiles.isStale(nowMs = 10_000L, modifiedMs = 0L))
        assertTrue(PreviewTempFiles.isStale(nowMs = 3 * day, modifiedMs = day, maxAgeMs = day))
        assertFalse(PreviewTempFiles.isStale(nowMs = day + 1_000L, modifiedMs = day, maxAgeMs = day))
    }

    @Test fun staleTempDirectoriesAreDeleted() {
        val root = Files.createTempDirectory("preview-temp").toFile()
        try {
            val old = File(root, "old").apply { mkdirs() }
            File(old, "a.pdf").writeText("a")
            val fresh = File(root, "fresh").apply { mkdirs() }
            File(fresh, "b.pdf").writeText("b")
            val now = System.currentTimeMillis()
            old.setLastModified(now - 2L * 24 * 60 * 60 * 1000)
            fresh.setLastModified(now)

            val removed = PreviewTempFiles.deleteStale(root, nowMs = now)
            assertEquals(1, removed)
            assertFalse(old.exists())
            assertTrue(fresh.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun shareCopyIsStreamedBoundedAndSafelyNamed() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        try {
            val file = PreviewShare.copyToCache(
                cache,
                "hello".byteInputStream(),
                "../../My Report.pdf"
            )
            assertNotNull(file)
            assertTrue(file!!.isFile)
            assertEquals("My Report.pdf", file.name)
            assertEquals("hello", file.readText())
            assertTrue(file.canonicalPath.contains("shared"))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun emptyShareCopyIsDiscarded() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        try {
            assertNull(PreviewShare.copyToCache(cache, ByteArray(0).inputStream(), "empty.pdf"))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun shareCopyClosesItsInput() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        var closed = false
        val source = object : java.io.ByteArrayInputStream("data".toByteArray()) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        try {
            assertNotNull(PreviewShare.copyToCache(cache, source, "report.pdf"))
            assertTrue(closed)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun shareCopyUsesAUniqueSessionPerCall() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        try {
            val first = PreviewShare.copyToCache(cache, "one".byteInputStream(), "a.pdf")
            Thread.sleep(2L)
            val second = PreviewShare.copyToCache(cache, "two".byteInputStream(), "a.pdf")
            assertNotNull(first)
            assertNotNull(second)
            assertTrue(first!!.absolutePath != second!!.absolutePath)
            assertEquals("one", first.readText())
            assertEquals("two", second.readText())
        } finally {
            cache.deleteRecursively()
        }
    }
}
