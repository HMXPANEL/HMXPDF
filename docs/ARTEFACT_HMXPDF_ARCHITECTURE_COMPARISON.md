# Artefact ↔ HMXPDF architecture comparison

**Date:** 2026-12-04
**Reference:** `Chethan616/Artefact` (`main`, `40fd78e`)
**Target:** `HMXPANEL/HMXPDF` (`feature/hmxpdf-quick-preview`, based on `0a458ac`)

This document compares the two architectures around document opening and Quick Preview. It
explains why the HMXPDF implementation keeps HMXPDF's engines and only borrows Artefact's window
and interaction model.

## 1. Artefact at a glance

Artefact is a single-engine application. Kotlin/Compose owns UI and state; a Rust library
(`libartefact.so`, UniFFI) owns PDF, Word, Excel, PowerPoint and image processing.

```text
external app
   │  VIEW / SEND (content:// or file://)
   ▼
QuickPreviewActivity (translucent, caller's task)
   │  DocumentFiles.workingCopy(uri)  → files/Documents/<hash>/<name>
   │  Engine.open(copy)               → Rust document handle
   ▼
QuickPreview.kt (Compose card)
   │  PageCanvas / PageImages (the viewer's own renderer)
   │  drag down → finish, drag up / Open → MainActivity
   ▼
MainActivity + viewer (same Rust document, re-opened from the copy or the granted URI)
```

Key properties:

- **One format layer.** `DocumentTypes`, `Engine` and the Rust crates decide what a file is; the
  preview, viewer and editors all speak the same model.
- **Always copies.** `DocumentFiles.workingCopy` copies the caller's file into app storage
  immediately, so Recents and Expand survive a one-visit grant.
- **Direct viewer reuse.** The card draws with `PageCanvas`/`PageImages`, not a separate thumbnail
  pipeline.
- **Window model.** `windowIsTranslucent`, transparent background, no system dim,
  `launchMode="standard"`, `taskAffinity=""`, `excludeFromRecents="true"`, optional
  `FLAG_BLUR_BEHIND` on Android 12+.
- **Expand contract.** `EXTRA_FROM_PREVIEW` + `EXTRA_LOCAL_COPY` tell `MainActivity` where the
  document came from and which local copy can be used if the URI grant is gone.

## 2. HMXPDF at a glance

HMXPDF is a multi-engine document toolkit. Different formats have purpose-built readers and
editors; `pdf-core` is the PDF primitive layer, `ocr-core` wraps OCR, and `office_engine` is an
optional out-of-process LibreOffice service.

```text
external app
   │  VIEW / SEND / SEND_MULTIPLE
   ▼
QuickPreviewActivity (translucent, exported)
   │  PreviewIntentParser (pure)
   │  QuickPreviewViewModel
   │      PDF   → pdf-core PdfViewerImpl (first page)
   │      Image → ImageIo.decode (bounded, EXIF)
   │      Text  → PreviewText (256 KB peek)
   │      Office→ UniversalDocumentConverter → PdfViewerImpl
   │              └ optional OfficeEngineService (LibreOffice)
   ▼
QuickPreviewScreen (Compose card)
   │  Open → DocumentActivity (ACTION_VIEW, ClipData, NEW_DOCUMENT|NEW_TASK)
   ▼
Existing routing: MainActivity → DocsApp → Pdf/Docx/Spreadsheet/Image viewer
```

Key properties:

- **Format-specific engines.** HMXPDF does not force everything through one model; DOCX has an
  editor, XLSX a grid, images an editor, PDF `pdf-core`. Quick Preview reuses each existing reader
  through one `PreviewKind` switch.
- **Copy only when necessary.** A seekable `content://` descriptor is rendered directly; a bounded
  copy (256 MB) is made only for providers that cannot supply one. Office sources with an unknown
  size are bounded to 24 MB before conversion.
- **Separate full window.** `DocumentActivity : MainActivity` with
  `documentLaunchMode="intoExisting"` and `autoRemoveFromRecents="true"` remains the full viewer.
  It is now `exported="false"`; Quick Preview is the only external entry point.
- **Existing provider/FileProvider setup.** `${applicationId}.provider` already exposes
  `cache/shared/`; Share and Open with write there, so no new authority or permission is needed.
- **Existing settings.** `AppSettingsManager` (SharedPreferences `clearpdf_settings`) owns the
  toggle; the preview activity reads it before drawing anything.

## 3. Side-by-side comparison

| Concern | Artefact | HMXPDF | Consequence for the port |
|---|---|---|---|
| Document engine | Rust/UniFFI, one library | `pdf-core` + converters + editors + optional LibreOffice | Keep HMXPDF engines; adapt the card and hand-off |
| Preview rendering | Reuses full `PageCanvas`/`PageImages` | First-page bitmap via `PdfViewerImpl`, bounded text/image | Simpler preview, no second renderer |
| Format detection | `DocumentTypes` + engine probing | `PreviewKindResolver` + `DocKind` + MIME/extension | Pure, JVM-testable |
| Working copy | Always copied to `files/Documents/<hash>` | Copy only for non-seekable PDF / unknown-size Office | Less disk, more provider edge cases handled explicitly |
| Expand target | `MainActivity` + `EXTRA_LOCAL_COPY` | `DocumentActivity` + original URI + ClipData | Full viewer already creates its own working copy/mirror |
| Window | Translucent activity, caller's task | Same, `taskAffinity=""`, `excludeFromRecents` | Back returns to caller |
| Dim/blur | App scrim + system blur | Same, blur capability-checked | Graceful on old devices/battery saver |
| Card UI | Liquid glass, 84 %, 34 dp | HMXPDF tokens, 76 %, 30 dp | Design language preserved, no assets copied |
| Menu | Share/Save/Open with on a copy | Same, FileProvider `shared/preview` | No new permission |
| Settings | `quickPreview` pref + desk row | `quick_preview` pref + File handling row | Off = immediate forward |
| Password PDF | In-card password state/unlock | Honest state + Open to viewer | Smaller scope, no duplicated unlock UI |
| Recents | Copy survives grants; preview can reopen | Preview adds no Recents entry; full viewer owns recents | Avoid duplicate tasks/entries |
| Tests | Kotlin UI tests + Rust engine tests | 425 JVM tests; preview pure layer has 27 | Android-free logic is fully unit-tested |

## 4. Why the HMXPDF port is not a copy

1. **Engine mismatch.** Artefact's Rust handles layout/pagination uniformly. HMXPDF's DOCX, XLSX,
   PPTX and PDF paths are different code with different progress/error models. The preview uses
   `UniversalDocumentConverter` and then the same PDF renderer, which keeps one first-page path
   for all Office families.
2. **Existing external entry point.** HMXPDF used `DocumentActivity` directly. Moving filters to a
   new activity is only safe if the old direct flow is preserved when the setting is off; that is
   why `QuickPreviewActivity` forwards immediately in that case.
3. **Provider variety.** HMXPDF already supports `content://` and `file://` from many providers
   (SAF, MediaStore, chat apps). `PdfRenderer` requires a seekable descriptor, so the port keeps a
   bounded fallback copy instead of Artefact's unconditional copy.
4. **No new permissions.** Artefact owns its FileProvider and storage flow. HMXPDF already has a
   FileProvider and MediaStore/legacy save code; the preview reuses them instead of adding
   `WRITE_EXTERNAL_STORAGE` or a new provider.
5. **Design language.** HMXPDF has its own `LiquidGlassColors`, typography and corner radii. The
   card uses those tokens, not Artefact's glass components or branding.

## 5. State flow

```text
Intent
  │
  ├─ PreviewIntentParser.parse ── Rejected ── finishQuietly()
  │
  └─ Accepted(PreviewRequest)
        │
        ├─ setting off ── launchFull(animate=false) ── DocumentActivity ── finishQuietly()
        │
        └─ setting on
              │
              ├─ QuickPreviewViewModel.load(request)
              │     Loading → Ready(kind, bitmap|text, meta)
              │             └→ Problem(kind, name, size)
              │
              └─ QuickPreviewScreen
                    Close/Back/scrim/down → finishQuietly()
                    Open/up               → launchFull(animate=true)
                    Share/Save/Open with  → action on a streamed copy
```

`QuickPreviewViewModel` keys a load by `uri|mime|itemCount`, so a configuration change or a
re-delivered intent does not parse twice. `onCleared` cancels the job and recycles the live bitmap.

## 6. Window and task model

| Attribute | Value | Reason |
|---|---|---|
| `windowIsTranslucent` | `true` | The caller stays visible underneath |
| `windowBackground` | transparent | No opaque flash before Compose draws |
| `backgroundDimEnabled` | `false` | The app draws its own scrim at the intended opacity |
| `windowAnimationStyle` | `@null` | Compose and the custom Open animation own the transition |
| `launchMode` | `standard` | One preview per hand-off; no singleton reuse |
| `taskAffinity` | `""` | Do not pull the file into HMXPDF's main task |
| `excludeFromRecents` | `true` | A preview is not a document window |
| `configChanges` | orientation, screen size, smallest size, keyboard, uiMode, density | Rotation/dark-mode changes do not recreate the card |
| Open flags | `NEW_DOCUMENT | NEW_TASK | GRANT_READ` | Full viewer gets its own Recents window and the read grant |
| Open extras | `ClipData` + `EXTRA_TITLE` | Grant transfer and a real document name |

## 7. Security boundaries

- **No overlay.** No `SYSTEM_ALERT_WINDOW`; the preview cannot draw over other apps.
- **No new service.** The preview adds no service and no background work of its own; the activity
  is the whole preview lifecycle. The optional Office engine, when installed, may use its existing
  isolated `OfficeEngineService` for a conversion, but that is the engine's own bounded lifecycle,
  not a preview service, and nothing survives Close.
- **No network.** The `preview/` package has no HTTP/socket code and the default manifest has no
  `INTERNET` permission.
- **No write to originals.** The preview never opens the source for write; Share/Save/Open-with
  create new files.
- **Explicit schemes.** Only `content://` and `file://` are accepted; `http(s)`, `javascript:` and
  arbitrary schemes are rejected before any provider call.
- **Bounded work.** Text 256 KB peek / 20k rendered chars; PDF fallback 256 MB; Office 24 MB;
  image 2048 px / 4 MP; one PDF page at ≤1200 px wide and ≤2400 px tall.
- **Safe names.** Path separators, control characters, reserved Windows names, trailing dots and
  over-long names are handled; duplicates get a suffix.

## 8. Trade-offs accepted

| Trade-off | Why it is acceptable |
|---|---|
| First page only | A preview answers "is this the file I meant?"; full multi-page reading belongs to the viewer |
| No in-card password entry | The full viewer already has the unlock flow; duplicating it risks inconsistent state |
| Office preview depends on the optional engine for ODF/legacy | HMXPDF's built-in converter covers OOXML/PDF; showing an honest state is better than fake text |
| No persistent preview copy | The full viewer creates its own working copy; the preview should not double storage |
| No double-tap zoom | Pinch covers the preview use case; adding double-tap risks conflicting with drag/scroll |
| No device test in this environment | CI covers compile/lint/unit; a manual checklist is documented for the maintainer |
