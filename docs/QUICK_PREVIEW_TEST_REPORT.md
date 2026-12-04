# Quick Preview test report

**Date:** 2026-12-04
**Branch:** `feature/hmxpdf-quick-preview`
**Base:** `release/hmxpdf-2.1.1-build` (`0a458ac`)

## 1. Strategy

The preview has two layers:

1. **Pure decisions** — intent parsing, scheme validation, kind/MIME resolution, name safety,
   size formatting, drag thresholds, error classification, text bounds, temp cleanup and streamed
   copies. These are plain Kotlin objects with no Android calls at runtime, so they run as JVM
   tests in `app/src/test` (this project has no Robolectric/androidTest setup).
2. **Android integration** — the activity, Compose card, provider I/O, FileProvider, MediaStore,
   blur and window translucency. These are covered by compilation, Android lint and the CI
   `assemblePlayDebug` gate; runtime behaviour requires a device/emulator and is listed as a manual
   checklist in §6.

No existing test was modified or weakened.

## 2. New tests

`app/src/test/java/com/hmx/pdf/preview/PreviewContractTest.kt` — **27 tests**.

### Intent parsing (8)

| Test | Assertion |
|---|---|
| `viewContentUriIsAcceptedVerbatim` | VIEW keeps `content://` exactly, MIME and count |
| `fileUriProvidesADecodedNameHint` | `file://` percent-decodes the display name |
| `sendUsesTheStreamExtra` | SEND reads `EXTRA_STREAM` |
| `sendFallsBackToDataWhenTheCallerPutItThere` | SEND tolerates the URI in `data` |
| `sendMultipleTakesTheFirstStreamAndCountsThem` | first non-blank stream, count excludes blanks |
| `missingBlankAndForeignSchemesAreRejected` | NO_URI / EMPTY_URI / UNSUPPORTED_SCHEME |
| `genericMimeIsDropped` | `*/*` is not treated as a type |
| `schemeParsingRejectsMalformedPrefixes` | scheme grammar, `content`/`file` only |

### Extensions and kinds (4)

| Test | Assertion |
|---|---|
| `extensionParsingIsConservative` | case, multiple dots, hidden/trailing dots |
| `kindResolutionCoversTheSupportedFamilies` | PDF/image/text/Office/unsupported, ODF/RTF |
| `officePreviewIsGatedBySize` | 24 MB boundary and unknown size |
| `sizeFormattingIsReadableAndHonest` | B/KB/MB/GB, unknown size is null |

### Names and MIME (4)

| Test | Assertion |
|---|---|
| `sanitizeStripsPathsControlCharactersAndReservedNames` | traversal, Windows separators, `:`, NUL, `CON`, blank, `..` |
| `longNamesAreClampedButKeepTheirExtension` | 120-char cap keeps `.pdf` |
| `duplicateNamesAlwaysGetANewSuffix` | case-insensitive `(1)`, `(2)` |
| `extensionAndMimeHelpersAgree` | extension→MIME, fallback, `withExtension` |

### Gestures, failures, settings (3)

| Test | Assertion |
|---|---|
| `dragOutcomeUsesDensityAwareThresholds` | 110 dp/88 dp, fling both ways, zero density |
| `failuresMapToHonestStates` | ACCESS/PASSWORD/CORRUPT/UNSUPPORTED/TOO_LARGE/OTHER |
| `settingDefaultsToEnabledOnlyWhenNeverChosen` | null/true/false semantics |

### Bounded text (2)

| Test | Assertion |
|---|---|
| `binarySniffRejectsNulAndControlHeavyPayloads` | NUL/control ratio; empty/plain text accepted |
| `textPeekIsBoundedAndFlagsTruncation` | partial read, 20k render cap, truncation flag |

### Temp/share cleanup (6)

| Test | Assertion |
|---|---|
| `stalenessCoversUnknownAndOldFiles` | unknown mtime, one-day boundary |
| `staleTempDirectoriesAreDeleted` | old dir removed, fresh dir kept |
| `shareCopyIsStreamedBoundedAndSafelyNamed` | traversal name sanitised, content intact |
| `emptyShareCopyIsDiscarded` | zero-byte copy returns null and is removed |
| `shareCopyClosesItsInput` | source stream closed |
| `shareCopyUsesAUniqueSessionPerCall` | two same-name copies do not collide |

## 3. Existing tests

| Suite | Files | Tests |
|---|---|---|
| `app/src/test` | 55 (including the new file) | 402 (including 27 new) |
| `pdf-core/src/test` | 5 | 23 |
| `ocr-core/src/test` | 0 | 0 |
| **Total** | **60** | **425** |

The pre-change app suite was 375 tests; the 27 new tests are additive. `:pdf-core:test` and
`:ocr-core:test` are unchanged.

## 4. Commands

CI runs (`.github/workflows/android.yml`):

```bash
./gradlew testPlayDebugUnitTest :pdf-core:test :ocr-core:test \
  --rerun-tasks --stacktrace \
  -Dorg.gradle.jvmargs="-Xmx4g -Dfile.encoding=UTF-8" \
  -Pkotlin.daemon.jvmargs=-Xmx4g

./gradlew lintPlayDebug --stacktrace \
  -Dorg.gradle.jvmargs="-Xmx4g -Dfile.encoding=UTF-8" \
  -Pkotlin.daemon.jvmargs=-Xmx4g

./gradlew assemblePlayDebug --stacktrace \
  -Dorg.gradle.jvmargs="-Xmx4g -Dfile.encoding=UTF-8" \
  -Pkotlin.daemon.jvmargs=-Xmx4g
```

Local execution was not performed: this environment has no Android SDK/Gradle build permission
and the brief requires CI-only verification.

## 5. CI results

| Run | Purpose | Status |
|---|---|---|
| [HMXPANEL PR #1](https://github.com/HMXPANEL/HMXPDF/pull/1) | Proposed change | Open |
| [Target run 47288694975](https://github.com/HMXPANEL/HMXPDF/actions/runs/47288694975) | Official repo CI, head `329e1c0` | `action_required` — first-time contributor approval; a maintainer must approve |
| [Fork run 47288724961](https://github.com/tanishka1233/HMXPDF-quick-preview/actions/runs/47288724961) | Same commit, same workflow | **success** (build + release-guard) |

### Fork `build` job — green

| Step | Result |
|---|---|
| Run JVM unit tests (`testPlayDebugUnitTest :pdf-core:test :ocr-core:test --rerun-tasks`) | success, 3m12s |
| Run Android lint (`lintPlayDebug`) | success, 0 errors (19 warnings, 2 hints; 72 errors/308 warnings/8 hints remain baseline-filtered) |
| Build debug APK (`assemblePlayDebug`) | success, 2m29s |
| Upload debug APK | success, `hmx-pdf-debug-apk`, 172,831,927 bytes |

Artifact: https://github.com/tanishka1233/HMXPDF-quick-preview/actions/runs/47288724961/artifacts/15819992878

### Earlier failure and fix (kept for accuracy)

Run `47287196813` failed `lintPlayDebug` with eight `AppLinkUrlError`s on the canonical
`macroEnabled` MIME spellings in both the VIEW and SEND filters:

```text
AndroidManifest.xml:85: Error: Mime-type matching is case sensitive and should only use
lower-case characters [AppLinkUrlError]
```

Commit `329e1c0` keeps the canonical uppercase entries (Android matches MIME types
case-sensitively) but marks those four entries `tools:ignore="AppLinkUrlError"` and adds their
lower-case variants. Lint then passed with 0 errors. The same run's `release-guard` had a transient
plugin-portal resolution failure for `org.gradle.toolchains.foojay-resolver-convention:1.0.0`
(`settings.gradle.kts` unchanged from the green base branch); the two later runs passed the guard.

### `release` job

Skipped by design on a branch push. No release was published.

## 6. Manual device checklist (not executed here)

These are the checks that cannot be performed in this environment. Each should be run on an
Android 10+ device and, for the legacy Downloads path, an Android 7–9 device/emulator.

### Window and gestures

1. Open a PDF from WhatsApp/Telegram/Gmail → HMXPDF appears as a card over the chat; the chat is
   visible around it and unchanged after Close.
2. Back, Close, tap on the dim and drag the header down all return to the same chat position.
3. Drag the header up or tap Open → full viewer opens; Back from the viewer returns to the chat.
4. Pinch the page → zoom 1–4×, pan is bounded; text preview scrolls without moving the card.
5. Rotate the device and toggle dark mode → card keeps its document and state.
6. Android 12+ with blur enabled → background is blurred; battery saver removes blur but the card
   still works. Android 6–11 → no crash, no blur.

### Formats

7. PDF (multi-page, large, password-protected, corrupt) → real first page, PASSWORD state, or
   CORRUPT state; Open always available.
8. DOCX, XLSX, PPTX → first page; large >24 MB → honest "too large" state.
9. ODT/ODS/ODP with the optional Office engine installed → first page; without it → "Preview not
   available", never raw text.
10. PNG/JPEG/HEIC with EXIF rotation → upright, bounded; TXT/CSV/MD → bounded text with the
    truncation note; unknown ZIP/EPUB → unsupported state.

### URI and storage

11. `content://` from MediaStore, SAF, a chat app and a provider that revokes on finish → preview
    works; Open still works; revoked grant shows ACCESS instead of crashing.
12. `file://` from a file manager → preview and Open work.
13. Share → chooser receives a readable copy; Open with → external app opens it.
14. Save to Downloads → new file under `Downloads/HMXPDF`, original untouched; save the same name
    twice → no overwrite (`name (1).ext`).
15. Android 7–9 Save → permission prompt only on first save; file lands in public Downloads.
16. Kill the app process while the card is open, then reopen from the caller → card reloads or
    shows ACCESS; no crash.
17. After 24 h, old `cache/shared/preview` sessions are gone on the next share.

### Settings and regression

18. Settings → File handling → Quick Preview off → external document goes straight to the old full
    viewer with no card; turn it on again → card returns.
19. Existing launcher, shortcuts, recent files, DOCX/XLSX editors and PDF tools still work.
20. The chooser shows exactly one HMXPDF entry (no duplicate `DocumentActivity` row).

## 7. Limitations

- **No device/emulator:** translucency, cross-window blur, provider grants, FileProvider,
  MediaStore, rotation and process death are not runtime-verified in this environment.
- **No local build:** compilation/lint/tests must be read from CI.
- **Target CI approval:** the official run is `action_required` until a maintainer approves it.
- **Optional engine:** ODF/legacy Office preview coverage depends on the separately delivered
  LibreOffice engine; the honest failure path is tested by classification, not by installing the
  engine.
- **Fork runner plugin resolution:** one early guard attempt failed transiently while resolving a
  Gradle plugin; two later runs, including the final green run, passed the same guard.
