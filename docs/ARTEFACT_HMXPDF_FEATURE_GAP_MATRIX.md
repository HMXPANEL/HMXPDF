# Artefact ↔ HMXPDF feature gap matrix

**Date:** 2026-12-04
**Scope:** repository-level features plus a detailed Quick Preview sub-matrix.
**Status vocabulary:** `IMPLEMENTED`, `PARTIALLY IMPLEMENTED`, `MISSING`, `NOT APPLICABLE`,
`UNVERIFIED`. **Priority:** `P0` (data loss/security/crash), `P1` (core), `P2` (quality),
`P3` (polish).

Legend for "After this change": HMXPDF state on `feature/hmxpdf-quick-preview`, not the state of
`release/hmxpdf-2.1.1-build`.

## 1. Repository-level matrix

| # | Feature | Artefact | HMXPDF after this change | Evidence / gap | Status | Priority | Recommended action |
|---|---|---|---|---|---|---|---|
| 1 | Floating Quick Preview for external documents | Yes (activity + card) | Yes (activity + card) | `preview/QuickPreview*`, manifest, theme | IMPLEMENTED | P1 | Device verification |
| 2 | Settings toggle for Quick Preview | Yes (`quickPreview` pref) | Yes (`quick_preview` pref) | `Preferences.kt`, `SettingsScreen.kt` | IMPLEMENTED | P2 | — |
| 3 | Direct-open fallback when preview is off | Yes | Yes (activity forwards and finishes) | `QuickPreviewActivity.onCreate` | IMPLEMENTED | P2 | — |
| 4 | PDF first-page preview | Yes | Yes (`pdf-core`) | `QuickPreviewViewModel.loadPdf` | IMPLEMENTED | P1 | Device check on encrypted PDF |
| 5 | Image preview | Yes | Yes (`ImageIo`, bounded) | `loadImage` | IMPLEMENTED | P2 | — |
| 6 | Text/TXT/CSV/Markdown preview | Yes | Yes (bounded 256 KB peek) | `readTextPeek`, `PreviewText` | IMPLEMENTED | P2 | — |
| 7 | DOCX/XLSX/PPTX preview | Yes (Rust) | Yes (existing converter) | `loadOffice` → `UniversalDocumentConverter` | IMPLEMENTED | P1 | Verify large files and embedded images |
| 8 | DOC/XLS/PPT/ODF/RTF preview | Yes (Rust) | Depends on optional Office engine; honest failure otherwise | `PreviewKindResolver.officeExtensions`, `OfficeEngine` | PARTIALLY IMPLEMENTED | P1 | Keep honest state; document engine requirement |
| 9 | Password-protected PDF | Unlock inside the card | Honest state + Open to the full viewer | `PreviewErrors.PASSWORD`, `ProblemBody` | PARTIALLY IMPLEMENTED | P2 | Optional inline password prompt later |
| 10 | Corrupt/unsupported file | Sad state with reason | Six honest states with reason | `PreviewState.Problem` | IMPLEMENTED | P2 | — |
| 11 | Multi-file SEND_MULTIPLE | Shows the first, document counts them | Shows the first, counts them | `PreviewIntentParser` | PARTIALLY IMPLEMENTED | P3 | Add a queue/next-item affordance later |
| 12 | Share / Save / Open with from the card | Yes | Yes, on a streamed copy | `QuickPreviewActivity`, `PreviewShare`, `PreviewDownloads` | IMPLEMENTED | P1 | Device check on Android 7–9 Downloads |
| 13 | No overlay permission, no floating service | Yes | Yes | Manifest grep; no `SYSTEM_ALERT_WINDOW`/service | IMPLEMENTED | P1 | — |
| 14 | No network/analytics/uploads in preview path | Yes | Yes (default manifest has no INTERNET) | Manifest; no network APIs in `preview/` | IMPLEMENTED | P1 | — |
| 15 | Blur behind card on Android 12+ | Yes | Yes, best effort | `enableBlurBehindWhenAvailable` | IMPLEMENTED | P3 | Device check |
| 16 | Pinch-zoom/double-tap zoom in preview | Yes (reuses full viewer canvas) | Pinch-zoom only (single page) | `ZoomablePage` | PARTIALLY IMPLEMENTED | P2 | Add double-tap later |
| 17 | Vertical scroll through all pages in preview | Yes | No; first page only | `loadPdf` renders page 0 | PARTIALLY IMPLEMENTED | P2 | Consider bounded multi-page thumbnails |
| 18 | Read aloud / text-to-speech | Yes | No | No TTS service or read-aloud screen | MISSING | P2 | Separate feature, not preview scope |
| 19 | Certificate/digital-ID signing | Yes | No (stamp signatures only) | `SignatureManager`, `FillFormScreen` | PARTIALLY IMPLEMENTED | P2 | Separate security-sensitive feature |
| 20 | Notes/to-do/voice desk | Yes | No | Product scope | NOT APPLICABLE | P3 | Do not add |
| 21 | Destructive page crop | Yes | Reading margin crop only | `PdfViewerScreen` crop is view-level | PARTIALLY IMPLEMENTED | P2 | Add a page-op crop tool if requested |
| 22 | Office formula recalculation | Yes | Preserved, not recalculated | README "honest limits"; `SpreadsheetParser` | PARTIALLY IMPLEMENTED | P2 | Keep documented; don't fake |
| 23 | Word export to ODT/RTF/HTML/Markdown | Yes | DOCX + PDF only | `DocxEditorScreen`, `DocxPdfWriter` | PARTIALLY IMPLEMENTED | P2 | Add format exports later |
| 24 | Android 10+ only | Yes | Android 6+ | minSdk 23 vs 29 | NOT APPLICABLE | — | Keep API guards in preview |
| 25 | Runtime device verification of translucency/URI grants | (not repeated here) | Not executed in this environment | No device/emulator | UNVERIFIED | P1 | Manual checklist in test report |

## 2. Quick Preview capability matrix

| Capability | Requirement | Artefact behaviour | HMXPDF behaviour | Evidence | Status |
|---|---|---|---|---|---|
| Window type | Translucent activity, not overlay | `windowIsTranslucent`, transparent | `Theme.HMXPDF.QuickPreview` | themes + manifest | IMPLEMENTED |
| System dim | Disabled in window, app draws its own | `backgroundDimEnabled=false` | same | themes | IMPLEMENTED |
| Caller visible | Yes | Yes | Yes (translucent, no dim) | architecture | IMPLEMENTED |
| Card size | Compact floating card | 84 % height, 34 dp | 76 % height, 30 dp | `QuickPreviewScreen` | IMPLEMENTED |
| Scrim | Dim behind card | 32 %/50 % | 32 %/50 % | `QuickPreviewScreen` | IMPLEMENTED |
| Blur | Optional 12+ | `FLAG_BLUR_BEHIND` | same, capability-checked | `QuickPreviewActivity` | IMPLEMENTED |
| Corners | Rounded | 34 dp | 30 dp | card | IMPLEMENTED |
| Entrance/exit | Animated | rise/fold | rise/fold + custom Open transition | `Animatable`, `res/anim` | IMPLEMENTED |
| Filename | Shown | Yes | Yes (provider DISPLAY_NAME, sanitised) | `queryIdentity` | IMPLEMENTED |
| Size | Shown | Yes | Yes, or "Size unknown" | `formatPreviewSize` | IMPLEMENTED |
| Type/pages | Shown | Yes | Type + page count + dimensions | `metaLine` | IMPLEMENTED |
| Close button | Yes | Yes | Yes | `RoundIcon` | IMPLEMENTED |
| Back | Closes | Yes | `BackHandler` | screen | IMPLEMENTED |
| Tap outside | Closes | Yes | scrim clickable | screen | IMPLEMENTED |
| Drag down | Closes | 110 dp | 110 dp | `PreviewDrag` | IMPLEMENTED |
| Drag up | Opens | 88 dp | 88 dp | `PreviewDrag` | IMPLEMENTED |
| Open button | Full viewer | Yes | Yes | `launchFull` | IMPLEMENTED |
| Pinch zoom | Where renderer supports | Yes | Yes (1–4×, clamped pan) | `ZoomablePage` | IMPLEMENTED |
| Scroll conflict | Must not conflict | Header-only drag | Header-only drag | `Header` pointerInput | IMPLEMENTED |
| More menu | Share/Save/Open with only if functional | Yes | Yes (all three functional) | menu + handlers | IMPLEMENTED |
| Share | Real copy | Yes | streamed copy + FileProvider | `PreviewShare` | IMPLEMENTED |
| Save to Downloads | No overwrite | Yes | MediaStore/legacy unique names | `PreviewDownloads` | IMPLEMENTED |
| Open with | Chooser | Yes | Yes | `openWithCurrent` | IMPLEMENTED |
| Password | Honest | Asks in card | Honest state + Open | `PreviewErrors` | PARTIAL |
| Unsupported | Honest + Open | Yes | Yes | `ProblemBody` | IMPLEMENTED |
| Corrupt | Honest + Open | Yes | Yes | `PreviewErrors.CORRUPT` | IMPLEMENTED |
| Revoked grant | Honest | Yes | `ACCESS` state | `PreviewErrors` | IMPLEMENTED |
| Too large | Honest | Card shows error | `TOO_LARGE` state, Office >24 MB gate | `PreviewLimits` | IMPLEMENTED |
| Rotation | Keep state | Yes | `configChanges` + retained ViewModel | manifest | IMPLEMENTED |
| Process death | Restore from intent | Yes (Android recreates) | Intent re-parsed; grant may be gone → ACCESS | architecture | PARTIAL (by design) |
| Cleanup | Temp copies/handles | `DocumentFiles.cleanup` | 24 h stale cleanup, close/recycle | `PreviewCleanup`, ViewModel | IMPLEMENTED |

## 3. Format coverage matrix

| Format | HMXPDF full viewer | Quick Preview | Rendering source | Honest state when engine missing |
|---|---|---|---|---|
| PDF | Yes | Yes, first page | `pdf-core` / `PdfRenderer` | n/a |
| PNG/JPEG/WebP/BMP/GIF/HEIC | Yes | Yes, bounded | `ImageIo` | n/a |
| TXT/LOG/MD/CSV | Yes | Yes, 20k chars of a 256 KB peek | `PreviewText` | n/a |
| DOCX/DOCM/DOTX/DOTM | Yes | Yes, first page | `UniversalDocumentConverter` | n/a |
| XLSX/XLSM/XLSB/XLTX/XLS | Yes | Yes, first page | converter | n/a |
| PPTX/PPTM/PPSX/PPT | Yes | Yes, first page | converter / `PptxRenderer` | n/a |
| DOC/DOT | Yes | Yes, first page | converter (`PDFBox`) | n/a |
| ODT/ODS/ODP (+ templates) | With optional engine | Yes when engine present | `OfficeEngine` → converter | "Preview not available" |
| RTF | Yes (as text conversion) | Yes (text conversion) | converter `SourceKind.TEXT` | n/a |
| OTT/OTS/OTP | Optional engine | Optional engine | `OfficeEngine` | "Preview not available" |
| Unknown/zip/epub/apk | No | No | — | "Preview not available" |

Note: ODF/legacy Office previews never silently show a text dump. The preview either renders the
real converted page or shows the unsupported state with Open.

## 4. URI and storage matrix

| Case | Handling | Evidence |
|---|---|---|
| `content://` with temporary read grant | Read while the activity lives; copy only when needed | `PreviewIntentParser`, `QuickPreviewViewModel`, `PreviewShare` |
| `file://` | Accepted; name decoded from the path | `PreviewUri.nameHint` |
| `http(s)`/other schemes | Rejected before any I/O | `PreviewIntentParser` |
| Non-seekable provider | Bounded 256 MB fallback copy for PDF; 24 MB for Office | `copyToTemp` |
| One-visit grant for Share/Open-with | Streamed copy in `cacheDir/shared/preview` with a FileProvider grant | `PreviewShare.copyToCache` |
| Grant revoked before load | `FileNotFoundException`/`SecurityException` → ACCESS | `PreviewErrors` |
| Duplicate names | `name (1).ext`, case-insensitive; MediaStore rows never overwrite | `PreviewFileNames.unique` |
| Path traversal / control chars / reserved names | Stripped or prefixed | `PreviewFileNames.sanitize` |
| Password PDF | No write; honest state | `PreviewErrors.PASSWORD` |
| Corrupt/unsupported | Honest state; original untouched | `PreviewErrors` |
| Rotation/recreation | State kept in ViewModel; intent re-parsed on process death | `QuickPreviewViewModel`, manifest `configChanges` |
| Large document | Streaming/bounded; never whole-file read for text/PDF fallback | `PreviewLimits` |
| Temp cleanup | Share sessions older than 24 h deleted on next use | `PreviewTempFiles.deleteStale` |
| Original data | Never opened for write by the preview | No write paths in `preview/` |
| Duplicate previews of the same file | Each share action gets a unique session dir | `PreviewShare` |

## 5. Priority summary

- **P0:** none open. No write to originals, no overlay/service, no new permissions, bounded copies,
  safe names, explicit scheme rejection.
- **P1:** device verification of translucency, provider grants, Open hand-off, MediaStore save;
  optional Office engine coverage for ODF/legacy formats.
- **P2:** inline password unlock, multi-page preview, double-tap zoom, read-aloud, certificate
  signing, destructive crop, richer Office export.
- **P3:** multi-file queue, animation polish, additional blur tuning.

## 6. Deliberate non-goals

- Copying Artefact's Rust engine, glass rendering or visual assets.
- Adding notes/to-do/voice desk features to HMXPDF.
- Adding overlay or Picture-in-Picture permission/mode.
- Publishing a release or rewriting history.
