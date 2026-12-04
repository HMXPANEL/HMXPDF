# Quick Preview implementation report

**Branch:** `feature/hmxpdf-quick-preview`
**Base:** `HMXPANEL/HMXPDF` `release/hmxpdf-2.1.1-build` (`0a458ac`)
**Feature commit:** `734ecd8`
**Follow-up fixes:** `35df17e` (typeless Open hand-off), `329e1c0` (MIME-case lint)
**Date:** 2026-12-04

## 1. Summary

External documents now enter HMXPDF through a translucent `QuickPreviewActivity` that shows a
compact card over the calling app. Close/Back/tap-outside/down-drag returns to the caller; Open or
up-drag hands the file to the existing `DocumentActivity` full viewer. The feature is additive:
the old direct-open flow is preserved when the setting is off, and the full viewer, editors,
engines, package id, signing and release configuration are untouched.

No overlay permission, floating service, network call, analytics, upload or new runtime
permission is used by the preview path.

## 2. Files added

| File | Purpose |
|---|---|
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewActivity.kt` | Translucent entry point, settings forwarding, Open hand-off, Share/Save/Open-with, blur, quiet finish |
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewScreen.kt` | Compose card: scrim, header, body, drag, zoom, More menu, problem states |
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewViewModel.kt` | PDF/image/text/Office loading, provider identity, bounds, cleanup |
| `app/src/main/java/com/hmx/pdf/preview/PreviewState.kt` | Loading/Ready/Problem model |
| `app/src/main/java/com/hmx/pdf/preview/PreviewContract.kt` | Kinds, limits, size formatting, drag thresholds, error mapping, text peek, setting helper |
| `app/src/main/java/com/hmx/pdf/preview/PreviewIntentParser.kt` | Pure intent parsing, scheme validation, file-name hint |
| `app/src/main/java/com/hmx/pdf/preview/PreviewFileNames.kt` | Safe names, MIME by extension, extension addition, uniqueness |
| `app/src/main/java/com/hmx/pdf/preview/PreviewCleanup.kt` | Stale-copy cleanup + streamed share copy |
| `app/src/main/java/com/hmx/pdf/preview/PreviewDownloads.kt` | MediaStore/legacy Downloads save |
| `app/src/main/res/anim/preview_open_enter.xml` | Card → viewer enter |
| `app/src/main/res/anim/preview_open_exit.xml` | Card → viewer exit |
| `app/src/test/java/com/hmx/pdf/preview/PreviewContractTest.kt` | 27 JVM tests for the pure layer |

## 3. Files modified

| File | Change |
|---|---|
| `app/src/main/AndroidManifest.xml` | VIEW/SEND/SEND_MULTIPLE filters moved to `.preview.QuickPreviewActivity`; translucent theme/task attributes; `DocumentActivity` made `exported="false"` with its window attributes retained |
| `app/src/main/java/com/hmx/pdf/MainActivity.kt` | Prefer `EXTRA_TITLE` as the document name; accept RTF/PPT/ODF/OpenDocument MIME when routing the hand-off |
| `app/src/main/java/com/hmx/pdf/data/repository/Preferences.kt` | `DEFAULT_QUICK_PREVIEW_ENABLED`, `quick_preview` key, getter/setter |
| `app/src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt` | File handling toggle row with `Icons.Rounded.Visibility` |
| `app/src/main/res/values/strings.xml` | 32 new strings |
| `app/src/main/res/values-ar/strings.xml` | 32 new strings |
| `app/src/main/res/values-es/strings.xml` | 32 new strings |
| `app/src/main/res/values-it/strings.xml` | 32 new strings |
| `app/src/main/res/values-pt/strings.xml` | 32 new strings |
| `app/src/main/res/values-pt-rBR/strings.xml` | 32 new strings |
| `app/src/main/res/values-ru/strings.xml` | 32 new strings |
| `app/src/main/res/values/themes.xml` | `Theme.HMXPDF.QuickPreview` |
| `app/src/main/res/values-night/themes.xml` | `Theme.HMXPDF.QuickPreview` (night) |

No file in `pdf-core`, `ocr-core`, `office_engine`, the DOCX/XLSX/PPTX editors, the release
configuration, signing config, package id or version metadata was changed.

## 4. Requirements → implementation

| Requirement | Implementation |
|---|---|
| Translucent activity, not overlay | `Theme.HMXPDF.QuickPreview` + `windowIsTranslucent`; no `SYSTEM_ALERT_WINDOW` |
| Caller stays visible | Transparent window, no system dim, app scrim only around the card |
| Close/Back returns to caller | Scrim click, BackHandler, Close button, down drag, `finishQuietly()` |
| Open launches existing experience | `ACTION_VIEW` to `DocumentActivity` with ClipData/EXTRA_TITLE/grant |
| No permanent foreground service | The preview adds no service; optional Office conversion may use the existing isolated `OfficeEngineService` briefly, and nothing survives Close |
| Compact floating card | 76 % height, 94 % width, max 640×720 dp, 30 dp corners, shadow |
| Dim/blur | 0.32 light / 0.50 dark scrim; `FLAG_BLUR_BEHIND` on API 31+ when enabled |
| Rounded corners/animation | `RoundedCornerShape(30.dp)`, `Animatable` rise/fold |
| Filename/size/type/pages | Provider DISPLAY_NAME/SIZE, kind label, page count, image dimensions |
| Document preview | PDF page, image, text peek, Office first page |
| Close/Open/More | Header Close, footer Open, More with Share/Save/Open-with |
| More items only if functional | All three operate on real copies/choosers |
| HMXPDF design language | `LiquidGlassColors`, HMXPDF typography/corners; no Artefact assets |
| Drag down/up | 110 dp / 88 dp + 1800 px/s fling |
| Tap outside closes | Scrim click |
| Normal scrolling | Text body scroll; header-only drag |
| Pinch zoom | 1–4×, bounded pan, reset below 1.01× |
| PDF first, then Office, then images/text | `PreviewKind` order and loaders |
| Reuse existing readers | `PdfViewerImpl`, `ImageIo`, `UniversalDocumentConverter`, `OfficeEngine` |
| Honest unsupported state | Six `PreviewFailureKind` states with Open |
| content:// and file:// | `PreviewUri.isDocumentScheme` |
| Temporary grants | Read in place; ClipData on Open; streamed copy for Share/Open-with |
| Non-filesystem providers | ContentResolver query/descriptor + bounded fallback |
| Large docs | 256 KB text, 256 MB fallback, 24 MB Office, 1200×2400 PDF, 4 MP image |
| Revoked permissions | ACCESS state, no crash |
| Duplicate names | `unique()` suffix; MediaStore rows |
| Password PDFs | PASSWORD state + Open |
| Corrupt/unsupported | CORRUPT/UNSUPPORTED state + Open |
| Rotation/recreation | `configChanges`, retained ViewModel, intent reload after process death |
| Never read entire large file into RAM | Text bounded; PDF fallback streamed; Office gated; images sampled |
| Safe names | `sanitize()` |
| Cleanup | 24 h stale share cleanup, fallback deletion, renderer close, bitmap recycle |
| Preserve working copy | Preview never writes; full viewer owns its working copy |
| Correct grant when expanding | ClipData + `FLAG_GRANT_READ_URI_PERMISSION` |
| Recent docs don't rely on expired grants | Preview adds no Recents entry; existing Recent flow unchanged |
| Never overwrite original | No write path to source; Save creates a new entry |
| Close handles/bitmaps | `finally` + `onCleared` |
| Settings only | Existing `AppSettingsManager`; off forwards to old flow |
| Preserve Kotlin/Compose/engines/UI | Additive package + one settings row + manifest/theme wiring |
| Preserve legal/app id/signing/version | Untouched |
| Tests | 27 new JVM tests; existing suites untouched |
| No local Gradle/APK build | CI only |
| No force push/history rewrite/branch deletion on `HMXPANEL/HMXPDF` | None; the fork's own `release/hmxpdf-2.1.1-build` was fast-forwarded once to register Actions and is not the delivery branch |
| No secrets | None added |
| No release published | None |

## 5. Intent filters

One VIEW filter (content + file; PDF, Word, Excel, PowerPoint, ODF, RTF, text, images) and one
SEND/SEND_MULTIPLE filter with the same MIME set. Keeping one VIEW filter avoids duplicate chooser
labels and makes the match behaviour consistent. `DocumentActivity` no longer has filters, so
there is exactly one "Open with HMXPDF" entry.

## 6. Settings

- Key: `quick_preview`
- Default: `true`
- Location: `Settings → File handling → Quick Preview`
- Off behaviour: `QuickPreviewActivity` builds the viewer intent and starts `DocumentActivity`
  immediately, then finishes with no animation.

## 7. Design choices and trade-offs

- **First page only.** A preview answers "is this the right file?"; full reading stays in the
  viewer. No page cache is persisted.
- **Copy only when needed.** Seekable providers are read directly. Non-seekable PDFs and
  unknown-size Office files get a bounded copy. Artefact always copies; HMXPDF avoids the extra
  storage where Android allows it.
- **No in-card password entry.** The full viewer already owns the unlock flow; duplicating it
  would create two sources of truth.
- **No double-tap zoom.** Pinch is enough for a preview and avoids gesture conflicts.
- **Office honesty.** ODF/legacy formats route to OFFICE and either render through the optional
  engine or show "Preview not available". They never fall back to raw text.

## 8. Verification

### Tests

- New: 27 tests in `PreviewContractTest`.
- Existing: 402 app tests (including the new 27) / 23 `pdf-core` tests / 0 `ocr-core` tests =
  425 JVM tests total.
- No existing test was changed or weakened.

### CI

- Target repository PR: https://github.com/HMXPANEL/HMXPDF/pull/1
- Target CI run (latest commit): https://github.com/HMXPANEL/HMXPDF/actions/runs/47288694975
  → `action_required` (first-time-contributor approval; the maintainer must approve the run).
- Fork CI run (same commit `329e1c0`): https://github.com/tanishka1233/HMXPDF-quick-preview/actions/runs/47288724961
  → **success**: `build` (unit tests 3m12s, lint, `assemblePlayDebug`) and `release-guard` both
  green; the unsigned `release` job was skipped by design.
- An earlier fork run (`47287196813`) failed `lintPlayDebug` with eight `AppLinkUrlError`s for the
  canonical `macroEnabled` MIME spellings; `329e1c0` lists those entries with a scoped
  `tools:ignore` and adds their lower-case variants, after which lint reports **0 errors**.
  Its `release-guard` also hit a transient plugin-portal resolution failure; the re-run passed.

### APK

The green fork run uploaded the debug APK artifact:

- Artifact: `hmx-pdf-debug-apk` (172,831,927 bytes)
- Download: https://github.com/tanishka1233/HMXPDF-quick-preview/actions/runs/47288724961/artifacts/15819992878
  (GitHub sign-in required; artifacts expire).

Because direct write access to `HMXPANEL/HMXPDF` is denied for the authenticated account, the
verified artifact is attached to the fork run. No APK was published as a release.

## 9. Honest remaining gaps

1. **No device/emulator in this environment.** Translucency, provider grants, MediaStore save,
   blur and gesture feel are compile/lint/unit-covered but not runtime-verified. A manual checklist
   is in `QUICK_PREVIEW_TEST_REPORT.md`.
2. **Optional Office engine.** ODF/legacy Office previews depend on the optional engine. Without
   it the card shows an honest unsupported state; it never fakes a layout.
3. **First page only.** Multi-page preview and double-tap zoom are deliberately out of scope.
4. **Password PDFs** require Open for unlock; the card does not embed a password field.
5. **SEND_MULTIPLE** previews the first file and records the count; there is no queue/next UI yet.
6. **Target CI approval.** The PR run is `action_required`; only a maintainer can approve it on
   `HMXPANEL/HMXPDF`.

## 10. Safety confirmations

- No `SYSTEM_ALERT_WINDOW`, `SYSTEM_OVERLAY_WINDOW`, PiP or floating service.
- No new permission in `AndroidManifest.xml`.
- No network API in `com.hmx.pdf.preview`; default manifest still has no `INTERNET`.
- No analytics, account, upload or crash-reporting SDK added.
- No write to the caller's original document.
- No change to application id, package, signing, keystore, `versionCode`, `versionName`, release
  configuration, release guard or CI checks.
- No force push, history rewrite or branch deletion on `HMXPANEL/HMXPDF`. One fast-forward was
  applied to the fork's own `release/hmxpdf-2.1.1-build` branch to register the Actions workflow;
  the target repository's branches were untouched. No secret or release publication.
- `main` was not modified; all work is on `feature/hmxpdf-quick-preview`.
- Because push access to `HMXPANEL/HMXPDF` is denied, the branch lives in a fork
  (`tanishka1233/HMXPDF-quick-preview`) and is proposed through PR #1. The PR targets
  `HMXPANEL/HMXPDF:release/hmxpdf-2.1.1-build`.
