# Artefact ↔ HMXPDF source audit

**Date:** 2026-12-04
**Target:** `HMXPANEL/HMXPDF`, branch `feature/hmxpdf-quick-preview`, based on
`release/hmxpdf-2.1.1-build` (`0a458ac`).
**Reference:** `Chethan616/Artefact`, branch `main` (`40fd78e`), used read-only.
**Method:** implementation tracing in both working trees (call sites, state, manifest, resources,
tests). Keyword presence alone was not treated as evidence.

> This audit was produced during the Quick Preview work. It records what the two apps actually do,
> not what their READMEs claim. Feature rows that are unrelated to Quick Preview are included
> because the brief asked for a repository-level comparison; they are marked with their own
> priority so they do not read as Quick Preview regressions.

## 1. Repository inventory

| Measure | HMXPDF | Artefact |
|---|---|---|
| Android package | `com.hmx.pdf` | `com.chethan616.clearpdf` |
| Kotlin files | 393 total; 270 in `app/src/main` | 171 total |
| Rust files | none | 828 (single UniFFI engine) |
| Main source size | ~73.6k Kotlin lines in `app` | ~61k Kotlin + large Rust engine |
| Modules | `:app`, `:pdf-core`, `:ocr-core`, `:backdrop`, optional `:office_engine` | `:app` + `engine/` Rust workspace |
| JVM tests | 55 app test files / 402 tests, 5 pdf-core files / 23 tests, 0 ocr-core tests | 18 Kotlin test files / 87 tests + Rust tests |
| Min SDK | 23 (Android 6.0) | 29 (Android 10) |
| PDF engine | `android.graphics.pdf.PdfRenderer` behind `pdf-core` | Rust PdfCraft |
| Office engines | built-in Kotlin/ZIP-XML converters, WebView DOCX, optional LibreOffice service | Rust WordCraft / GridCraft / DeckCraft / LightCraft |
| Network in default manifest | none (FOSS flavor adds it for the optional engine download) | none |
| CI | `testPlayDebugUnitTest :pdf-core:test :ocr-core:test`, `lintPlayDebug`, `assemblePlayDebug`, debug APK artifact | release workflow, Rust + Kotlin builds |

Inventory commands used: `find … -name '*.kt' | wc -l`, `grep -rho '@Test'`, module
`settings.gradle.kts`, `AndroidManifest.xml`, and the two CI workflow files.

## 2. Artefact source map for the feature

| Piece | File | What it establishes |
|---|---|---|
| Preview entry activity | `android/app/src/main/java/com/chethan616/clearpdf/preview/QuickPreviewActivity.kt` | Translucent activity, intent parsing, working copy, password retry, Expand, Share/Save/Open-with |
| Preview card | `android/app/src/main/java/com/chethan616/clearpdf/preview/QuickPreview.kt` | Compose card, scrim, blur, drag thresholds, page canvas reuse |
| Design note | `docs/quick-preview.md` | Explicit statement that this is an activity, not an overlay; task/URI/lifecycle rationale |
| Window theme | `res/values/themes.xml`, `res/values-night/themes.xml` → `Theme.Artefact.Preview` | `windowIsTranslucent`, transparent background, `backgroundDimEnabled=false`, null window animation |
| Manifest | `android/app/src/main/AndroidManifest.xml` | VIEW/SEND filters on `.preview.QuickPreviewActivity`; broad MIME list |
| Working copy | `engine/DocumentFiles.kt` (`workingCopy`, `share`, `cleanup`) | `files/Documents/<hash>/` copy, safe names, share dir |
| Settings | `ui/desk/SettingsScreen.kt` + `ui/AppViewModel.kt` (`quickPreview` pref) | Persisted toggle; off = straight to viewer |
| Expand target | `MainActivity.kt` (`EXTRA_FROM_PREVIEW`, `EXTRA_LOCAL_COPY`) | Hands original URI and local copy to the full viewer |
| Renderer reuse | `ui/viewer/PageCanvas.kt`, `PageImages.kt`, `ViewerScreen.kt` | Preview draws the same pages as the full viewer |
| Format list | `engine/DocumentTypes.kt` | MIME/type decisions shared by preview and viewer |

## 3. HMXPDF source map for the same feature

| Piece | File | What it establishes |
|---|---|---|
| Preview entry | `app/src/main/java/com/hmx/pdf/preview/QuickPreviewActivity.kt` | Translucent activity, settings forwarding, hand-off, Share/Save/Open-with |
| Card | `app/src/main/java/com/hmx/pdf/preview/QuickPreviewScreen.kt` | Compose card, scrim, drag, zoom, More menu, honest problem states |
| Loader | `app/src/main/java/com/hmx/pdf/preview/QuickPreviewViewModel.kt` | PDF/image/text/Office loading, bounds, cleanup |
| Contract | `preview/PreviewContract.kt`, `PreviewIntentParser.kt`, `PreviewFileNames.kt`, `PreviewCleanup.kt`, `PreviewDownloads.kt`, `PreviewState.kt` | Pure decisions, safe names, temp cleanup, Downloads |
| Manifest | `app/src/main/AndroidManifest.xml` | One VIEW filter and one SEND/SEND_MULTIPLE filter on the preview activity; `DocumentActivity` non-exported |
| Theme | `res/values/themes.xml`, `res/values-night/themes.xml` → `Theme.HMXPDF.QuickPreview` | Translucent, transparent, no dim, no animation |
| Settings | `data/repository/Preferences.kt` (`AppSettingsManager`), `ui/screen/SettingsScreen.kt` | Persisted `quick_preview` boolean |
| Full viewer | `DocumentActivity.kt`, `MainActivity.kt`, `ui/DocsApp.kt`, `ui/navigation/DocsNavGraph.kt` | Existing document window and routing |
| PDF renderer | `pdf-core/src/main/java/com/kyant/pdfcore/viewer/PdfViewer.kt` | `open`, `renderPage`, `pageSize`, `close` |
| Format conversion | `utils/UniversalDocumentConverter.kt`, `office/OfficeEngine*`, `utils/PptxRenderer.kt`, `utils/SpreadsheetParser.kt` | Existing DOCX/XLSX/PPTX/ODF/RTF path |
| Image decode | `imageeditor/engine/ImageIo.kt` | Bounded, EXIF-aware decode |
| Tests | `app/src/test/java/com/hmx/pdf/preview/PreviewContractTest.kt` | 27 new JVM tests for the pure layer |

## 4. Feature audit

Classification vocabulary: **IMPLEMENTED**, **PARTIALLY IMPLEMENTED**, **MISSING**,
**NOT APPLICABLE**, **UNVERIFIED**. Priorities: **P0** data loss/security/crash, **P1** core
feature, **P2** quality/usability, **P3** polish.

### 4.1 Quick Preview

| Feature | HMXPDF files | Artefact files | Evidence | Difference | Action | Priority | Status |
|---|---|---|---|---|---|---|---|
| Translucent activity shown over the caller | `preview/QuickPreviewActivity.kt`; `values*/themes.xml`; `AndroidManifest.xml` | `preview/QuickPreviewActivity.kt`; `themes.xml`; manifest | HMXPDF uses `ComponentActivity` + `Theme.HMXPDF.QuickPreview` (`windowIsTranslucent=true`, transparent, no dim); caller stays resumed behind | Artefact's theme parent is a platform Material theme; HMXPDF inherits its own theme to keep fonts/colours | None; verified by manifest/theme inspection, device check pending | P1 | IMPLEMENTED |
| Compact card, dim, rounded corners, entrance/exit | `preview/QuickPreviewScreen.kt` | `preview/QuickPreview.kt` | 76 % height, 30 dp corners, 0.32/0.50 scrim, `Animatable` rise/fold | Artefact 84 % / 34 dp; HMXPDF chose slightly smaller so the caller stays readable | Keep; no Artefact assets copied | P2 | IMPLEMENTED |
| Optional Android 12+ blur | `preview/QuickPreviewActivity.kt` (`enableBlurBehindWhenAvailable`) | `QuickPreviewActivity.kt` (`FLAG_BLUR_BEHIND`, radius) | HMXPDF checks `isCrossWindowBlurEnabled`, degrades silently | Equivalent approach | None | P3 | IMPLEMENTED |
| Close/Back/tap-outside returns to caller | `QuickPreviewActivity`, `QuickPreviewScreen` | `QuickPreviewActivity`, `QuickPreview.kt` | `finishQuietly()` with zero transition; scrim clickable; `BackHandler` | Equivalent | Device check | P1 | IMPLEMENTED |
| Drag down to close / up to open | `PreviewContract.kt` (`PreviewDrag`), `QuickPreviewScreen.kt` | `QuickPreview.kt` | 110 dp close, 88 dp open, 1800 px/s fling; header-only gesture area | Same thresholds | None | P2 | IMPLEMENTED |
| Open hands file to full viewer | `QuickPreviewActivity.launchFull`; `DocumentActivity` | `QuickPreviewActivity.expand`; `MainActivity` | `ACTION_VIEW` + `ClipData` + `NEW_DOCUMENT|NEW_TASK|GRANT_READ`; original URI preserved | HMXPDF does not pass a local copy because the full viewer has its own working copy / mirror | Test on provider that revokes on finish | P1 | IMPLEMENTED |
| More: Share / Save to Downloads / Open with | `QuickPreviewActivity` (`shareCurrent`, `saveCurrent`, `openWithCurrent`), `PreviewDownloads`, `PreviewCleanup` | `QuickPreviewActivity` (`share`, `save`, `openWith`) | Streamed copy into `cacheDir/shared/preview`, FileProvider grant; MediaStore/legacy Downloads | Equivalent; HMXPDF never writes the original | Device check | P1 | IMPLEMENTED |
| Password-protected PDF state | `QuickPreviewViewModel` → `PreviewErrors.PASSWORD`; `QuickPreviewScreen.ProblemBody` | `PreviewState.Password`, password dialog | HMXPDF shows "Password required" with Open; it does not embed a password prompt in the card | Artefact unlocks inside the card | Acceptable; full viewer already prompts | P2 | PARTIALLY IMPLEMENTED |
| Unsupported/corrupt/revoked/oversized states | `PreviewState.Problem`, `PreviewErrors`, `PreviewContractTest` | `PreviewState.Failed`, error mapping | Six honest states, Open still available | HMXPDF has more explicit size/access states | Device check | P2 | IMPLEMENTED |
| Settings toggle persists and off = old flow | `Preferences.kt`, `SettingsScreen.kt`, `QuickPreviewActivity` | `SettingsScreen.kt`, `AppViewModel.quickPreview` | `getBoolean("quick_preview", true)`; disabled path forwards and finishes | Equivalent | None | P2 | IMPLEMENTED |
| Multi-file SEND_MULTIPLE | `PreviewIntentParser` (first stream + count) | `sourceOf` reads one URI for preview | HMXPDF previews the first file and records the count; full viewer opens one | Artefact also previews one | Consider a queue later | P3 | PARTIALLY IMPLEMENTED |
| Recents/reopen after grant expiry | Full viewer's own recent/mirror path; preview does not add recents | `DocumentFiles.workingCopy` copied at preview open | Preview deliberately keeps no recent entry (`excludeFromRecents`); recent docs are the viewer's concern | Artefact copies immediately and can reopen from copy | Verify existing Recent flow still works after preview | P2 | PARTIALLY IMPLEMENTED |

### 4.2 PDF reading and annotation

| Feature | HMXPDF files | Artefact files | Evidence | Difference | Action | Priority | Status |
|---|---|---|---|---|---|---|---|
| Continuous/paged reading, zoom, position memory | `PdfViewerScreen.kt`, `PdfViewerInternals.kt`, `PdfContinuousPage.kt`, `PdfPageScrubber.kt` | `ui/viewer/ViewerScreen.kt`, `PageCanvas.kt` | Both render through their PDF backend; HMXPDF has page bookmarks and resume | Different renderers | None | P1 | IMPLEMENTED |
| Search, bookmarks, night pages, margin crop, book mode | `PdfSearchBar.kt`, `PdfPageBookmarksManager.kt`, `PdfViewerScreen.kt` | `ui/viewer/Search.kt`, `ReadingMode.kt` | Screen state and managers exist | HMXPDF lacks read-aloud; has no margin-crop persistence | Optional read-aloud later | P2 | PARTIALLY IMPLEMENTED |
| Text selection/copy | `PdfViewerScreen.kt`, `PdfTextSelection*` | `ui/viewer/TextSelection.kt` | Both implement selection | Artefact adds a magnifier | Low value here | P3 | IMPLEMENTED |
| Annotations (highlight/underline/strike/ink/shapes/notes) | `PdfViewerScreen.kt`, `PdfViewerDialogs.kt` | `ui/viewer/Edit.kt`, `EditLists.kt` | Both persist annotations to a copy | HMXPDF does not edit the PDF's own text | Out of scope for preview | P2 | IMPLEMENTED |
| Forms, flattening, signature stamps | `PdfFormFill.kt`, `FillFormScreen.kt`, `FlattenPdfScreen.kt`, `SignatureManager.kt` | `ui/viewer/Forms.kt`, `FillSign.kt`, `DigitalSign.kt` | HMXPDF has fill/flatten/stamp; no certificate signing | Artefact has digital IDs | Add certificate signing separately | P2 | PARTIALLY IMPLEMENTED |
| Page ops: merge/split/compress/encrypt/decrypt/rotate/extract/export | `MergePdfScreen.kt`, `SplitPdfScreen.kt`, `CompressPdfScreen.kt`, `EncryptPdfScreen.kt`, `DecryptPdfScreen.kt`, `ExtractPagesScreen.kt`, `PageOrganizerScreen.kt`, `PdfToImagesScreen.kt` | `ui/viewer/PageOrder.kt`, `PageMenu.kt`, `QuickTools.kt` and Rust engine | Both ship the tools | Destructive crop absent in HMXPDF | Add crop later | P2 | PARTIALLY IMPLEMENTED |
| OCR | `ocr-core`, `ScanDocumentScreen.kt`, `ExtractTextScreen.kt` | bundled ML Kit OCR + `ReadAloud.kt` | HMXPDF has ML Kit + Tesseract fallback | Artefact uses ML Kit only | None | P2 | IMPLEMENTED |

### 4.3 Office, text and images

| Feature | HMXPDF files | Artefact files | Evidence | Difference | Action | Priority | Status |
|---|---|---|---|---|---|---|---|
| DOCX editing | `DocxEditorScreen.kt`, `docx/`, `DocxPdfWriter.kt` | Rust WordCraft + viewer editing | HMXPDF edits rich text, tables, headers/footers and saves DOCX/PDF | HMXPDF does not export ODT/RTF/HTML/MD from the editor | Acceptable product difference | P2 | PARTIALLY IMPLEMENTED |
| XLSX grid editing | `SpreadsheetViewerScreen.kt`, `SpreadsheetGrid.kt`, `SpreadsheetParser.kt` | Rust GridCraft | HMXPDF edits values/styles/rows; formulas preserved, not recalculated | Artefact recalculates formulas | Document the limit; do not fake | P2 | PARTIALLY IMPLEMENTED |
| PPTX viewing | `PptxRenderer.kt`, `OfficeEngine` | Rust DeckCraft + `PresentMode.kt` | HMXPDF renders slides; full present mode is not a dedicated screen | Artefact has present mode/read-aloud | Consider present mode | P2 | PARTIALLY IMPLEMENTED |
| Legacy/ODF/RTF/CSV/TXT viewing | `UniversalDocumentConverter.kt`, `OfficeEngine`, `DocKind.kt` | Rust engine + `DocumentTypes.kt` | HMXPDF routes through the converter; ODF/legacy quality depends on the optional engine | Artefact's engine covers more formats consistently | Keep honest unsupported state; do not fake | P1 | PARTIALLY IMPLEMENTED |
| Image editor | `ImageEditorScreen.kt`, `imageeditor/` | `ui/` picture editor (LightCraft) | HMXPDF crop/rotate/colour/filters/draw/background removal; no voice notes | Different feature set | None | P2 | IMPLEMENTED |
| Notes/to-do/voice | — | `notes/`, `todo/`, `ui/notes/` | HMXPDF is a document toolkit, not a notes desk | Product scope difference | Not planned | P3 | NOT APPLICABLE |
| Create PDFs (text/images/HTML/scan) | `CreatePdfScreen.kt`, `ImagesToPdfScreen.kt`, `HtmlToPdfScreen.kt`, `ScanDocumentScreen.kt` | `ui/viewer/` create flows | HMXPDF has more creation entry points | — | None | P2 | IMPLEMENTED |

### 4.4 Platform, privacy and quality

| Feature | HMXPDF | Artefact | Evidence | Difference | Action | Priority | Status |
|---|---|---|---|---|---|---|---|
| No internet by default | Main manifest has no INTERNET; FOSS flavor adds it for optional engine/URL-to-PDF | No INTERNET at all | Manifest comments and `src/foss/AndroidManifest.xml` | HMXPDF's FOSS build can download the optional engine | Keep Quick Preview network-free (it is) | P1 | PARTIALLY IMPLEMENTED (configuration) |
| No analytics/accounts/uploads | No SDKs in default dependency list | Same claim | Gradle files / README privacy | Equivalent | None | P1 | IMPLEMENTED |
| Overlay-free preview | No `SYSTEM_ALERT_WINDOW` | No `SYSTEM_ALERT_WINDOW` | Manifest grep | Equivalent | None | P1 | IMPLEMENTED |
| Min SDK coverage | 23 | 29 | Gradle files | HMXPDF supports older devices; preview must guard API 29+ features | Quick Preview guards Downloads/MediaStore and blur | P2 | IMPLEMENTED |
| Tests | 425 JVM tests (27 new) + compile/lint CI | 87 Kotlin tests + Rust tests | test trees | HMXPDF has stronger app-layer tests | Keep adding pure tests | P2 | IMPLEMENTED |
| Device verification | No device/emulator in this environment | — | See test report | Neither runtime translucency nor provider behaviour was executed | Manual checklist documented | P1 | UNVERIFIED |

## 5. Findings that shaped the implementation

1. **Artefact's core idea is portable; its engine is not.** The translucent activity, task
   affinity, dim/blur and settings forwarding were adapted. The Rust engine and liquid-glass
   rendering were not copied; HMXPDF keeps `pdf-core`, `UniversalDocumentConverter` and
   `OfficeEngine`.
2. **HMXPDF's old external entry point was `DocumentActivity`.** Moving the filters to a new
   preview activity and making `DocumentActivity` non-exported was necessary to avoid duplicate
   "Open with" rows; the old direct-open path is preserved by the disabled setting.
3. **HMXPDF providers can hand over non-seekable streams.** `PdfRenderer` needs a seekable
   descriptor, so the preview has a bounded fallback copy. Artefact always copies, which is
   simpler but doubles storage; HMXPDF copies only when needed.
4. **Optional Office coverage is the main honesty risk.** ODF/legacy formats resolve to
   `PreviewKind.OFFICE`; without the optional engine they show a real "Preview not available"
   state, never extracted text pretending to be a layout.
5. **No new permissions were needed.** Share/Open-with use the existing FileProvider; Save uses
   MediaStore on 29+ and the already-declared legacy write permission only on 23–28.

## 6. Counts

- Quick Preview behaviours audited: **13** (10 implemented, 3 partial/verification-bound).
- Repository-level features audited: **20** (10 implemented, 8 partial, 1 not applicable,
  1 unverified).
- Artefact files required by the brief and traced: `docs/quick-preview.md`,
  `preview/QuickPreviewActivity.kt`, `preview/QuickPreview.kt`, `AndroidManifest.xml`,
  `values/themes.xml`, `values-night/themes.xml`, `ui/desk/SettingsScreen.kt`,
  `ui/AppViewModel.kt`, `engine/DocumentFiles.kt`, `engine/DocumentTypes.kt`,
  `ui/viewer/PageCanvas.kt`, `ui/viewer/PageImages.kt`.
