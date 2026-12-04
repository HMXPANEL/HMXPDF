# Quick Preview architecture

**Branch:** `feature/hmxpdf-quick-preview`
**Base:** `release/hmxpdf-2.1.1-build` (`0a458ac`)
**Package:** `com.hmx.pdf.preview`

Quick Preview is a translucent Android `Activity` that receives a document from another app, shows
a compact card over the caller, and hands the file to HMXPDF's existing full document window when
the user chooses Open. It is not an overlay, not a floating window and not a background service.

## 1. Component map

| Component | File | Responsibility |
|---|---|---|
| Entry activity | `QuickPreviewActivity.kt` | Window setup, intent parsing, settings forwarding, Open hand-off, Share/Save/Open-with, blur, quiet finish |
| Card UI | `QuickPreviewScreen.kt` | Scrim, floating card, header, body switch, drag/fling, pinch-zoom, More menu, problem states |
| Loader | `QuickPreviewViewModel.kt` | Off-main-thread load, PDF/image/text/Office paths, provider identity, bounded copies, bitmap release |
| State model | `PreviewState.kt` | `Loading`, `Ready`, `Problem` |
| Contract | `PreviewContract.kt` | `PreviewRequest`, kind resolution, limits, drag thresholds, error mapping, text peek |
| Intent parser | `PreviewIntentParser.kt` | Pure VIEW/SEND/SEND_MULTIPLE parsing, scheme validation, file name hint |
| Safe names | `PreviewFileNames.kt` | Sanitising, MIME by extension, extension addition, uniqueness |
| Temp/share | `PreviewCleanup.kt` | Stale-copy cleanup, streamed share copy |
| Downloads | `PreviewDownloads.kt` | MediaStore (API 29+) and legacy public Downloads (23–28) |
| Tests | `app/src/test/java/com/hmx/pdf/preview/PreviewContractTest.kt` | 27 JVM tests for the pure layer |
| Manifest | `app/src/main/AndroidManifest.xml` | Exported preview activity, VIEW/SEND filters, non-exported `DocumentActivity` |
| Theme | `res/values/themes.xml`, `values-night/themes.xml` | `Theme.HMXPDF.QuickPreview` |
| Animation | `res/anim/preview_open_enter.xml`, `preview_open_exit.xml` | Card → full viewer hand-off |
| Setting | `Preferences.kt`, `SettingsScreen.kt` | `quick_preview` boolean + File handling row |
| Strings | `values*/strings.xml` (7 locales) | All preview copy |

## 2. Flow

```text
Other app
  │ ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE
  ▼
QuickPreviewActivity
  ├─ PreviewIntentParser.parse
  │    ├─ Rejected (no URI, blank, non-content/file scheme) → finishQuietly()
  │    └─ Accepted(PreviewRequest)
  │
  ├─ Quick Preview disabled?
  │    └─ yes → launchFull(animate=false) → DocumentActivity → finishQuietly()
  │
  └─ enabled
       ├─ enableEdgeToEdge + optional blur
       ├─ setContent { QuickPreviewScreen }
       └─ viewModel.load(request)
             ├─ queryIdentity (DISPLAY_NAME, SIZE)
             ├─ kindOf(name, mime)
             ├─ PDF   → PdfViewerImpl.open/renderPage/close
             ├─ IMAGE → ImageIo.decode (bounded)
             ├─ TEXT  → 256 KB peek, 20k chars
             ├─ OFFICE→ UniversalDocumentConverter → PdfViewerImpl
             └─ else  → Problem(UNSUPPORTED)
```

### Open

`launchFull` builds a fresh `ACTION_VIEW` intent for `DocumentActivity`:

- `setDataAndType(originalUri, resolvedMime)` — keeps the caller's address;
- `ClipData.newRawUri(displayName, originalUri)` — carries the temporary read grant to the new
  activity record;
- `EXTRA_TITLE` — a sanitised display name for the viewer/Recents;
- flags `FLAG_ACTIVITY_NEW_DOCUMENT | FLAG_ACTIVITY_NEW_TASK | FLAG_GRANT_READ_URI_PERMISSION`;
- optional `ActivityOptions.makeCustomAnimation` when opened from the card.

It does not copy the caller's intent, because a SEND intent may carry a list the viewer does not
read and often has no ClipData. Building one document intent is the only way to guarantee the
grant survives the preview finishing.

### Close

All close paths (`Close`, Back, scrim tap, downward drag) animate the card out and call
`finishQuietly()`, which suppresses the system transition before `finish()`.

## 3. Window and task model

`Theme.HMXPDF.QuickPreview` (both `values` and `values-night`):

```xml
<item name="android:windowIsTranslucent">true</item>
<item name="android:windowBackground">@android:color/transparent</item>
<item name="android:windowNoTitle">true</item>
<item name="android:backgroundDimEnabled">false</item>
<item name="android:windowContentOverlay">@null</item>
<item name="android:windowDisablePreview">true</item>
<item name="android:windowAnimationStyle">@null</item>
```

Manifest:

```xml
<activity
    android:name=".preview.QuickPreviewActivity"
    android:exported="true"
    android:excludeFromRecents="true"
    android:launchMode="standard"
    android:taskAffinity=""
    android:theme="@style/Theme.HMXPDF.QuickPreview"
    android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode|density" />
```

`DocumentActivity` keeps its own-window attributes but is now `exported="false"`. External
VIEW/SEND filters exist only on `QuickPreviewActivity`, so the chooser has one HMXPDF row.

## 4. Formats and bounds

| Kind | Detection | Loader | Bound |
|---|---|---|---|
| PDF | `.pdf` or `application/pdf` | `PdfViewerImpl` (existing) | One page; width 1200 px; height ≤2400 px |
| Image | image extension or `image/*` | `ImageIo.decode` (existing) | 2048 px long edge, 4 MP, EXIF applied |
| Text | `.txt/.csv/.md/.log` or `text/*` | `PreviewText` | 256 KB read, 20,000 chars rendered, binary sniff |
| Office | OOXML/ODF/legacy/RTF extensions or MIME | `UniversalDocumentConverter` → PDF renderer | 24 MB preview gate; unknown size bounded copy |
| Unsupported | everything else | — | Honest state with Open |

Office conversion is deliberately not attempted for files above 24 MB because the OOXML path holds
the package in memory. Larger files go to the full viewer via Open.

## 5. State and errors

```kotlin
sealed interface PreviewState {
    data class Loading(name, sizeBytes)
    data class Ready(name, sizeBytes, kind, mimeType, bitmap?, text?, pageCount?, …)
    data class Problem(name, sizeBytes, kind, detail?)
}
```

| `PreviewFailureKind` | Trigger examples | Card copy |
|---|---|---|
| `PASSWORD` | message contains "password"/"encrypted" | "Password required" → Open |
| `ACCESS` | `SecurityException`, `FileNotFoundException`, "permission"/"denied" | "Can't reach this file" → Open |
| `CORRUPT` | `IOException`, renderer failure, "not a pdf"/"corrupt"/"invalid" | "This file looks damaged" → Open |
| `TOO_LARGE` | `OutOfMemoryError`, `PreviewTooLargeException`, size gate | "Too large to preview" → Open |
| `UNSUPPORTED` | `UniversalDocumentException`, binary text | "Preview not available" → Open |
| `OTHER` | anything else | "Preview didn't work" → Open |

No exception is rendered as raw text; `detail` is retained for logs only.

## 6. URI and storage model

- Accepted schemes: `content://`, `file://` only.
- Resolution: provider `DISPLAY_NAME` and `SIZE` first; `AssetFileDescriptor`/`FileDescriptor`
  fallbacks; file-URI path hint.
- Direct read: `PdfViewerImpl.open` uses `ContentResolver.openFileDescriptor`, which needs a
  seekable descriptor.
- Fallback copy: a non-seekable provider is streamed to `cacheDir/preview/` with a 256 MB cap, then
  retried once. Password/access failures are not copied.
- Share/Open-with: the document is streamed into `cacheDir/shared/preview/<timestamp_nano>/<safe
  name>` and exposed through the existing `${applicationId}.provider`. `file_paths.xml` already
  exposes `shared/`.
- Save: MediaStore Downloads on API 29+ (`IS_PENDING`), public `Downloads/HMXPDF` on 23–28 with
  `name (n).ext` deduplication.
- Cleanup: share sessions older than 24 h are deleted on the next share; fallback copies are
  deleted in `finally`; the ViewModel recycles its bitmap in `onCleared`.

## 7. Settings

`AppSettingsManager` (SharedPreferences `clearpdf_settings`) stores `quick_preview`, default
`true`. `Settings → File handling → Quick Preview` toggles it and persists immediately.

When disabled, `QuickPreviewActivity` still parses the intent (so it can build a correct
ACTION_VIEW) and immediately starts `DocumentActivity`, then finishes with no animation. This is
the old direct-open path, not a second implementation.

## 8. Gestures and scrolling

- Header-only `detectVerticalDragGestures`; the body's scroll/zoom is untouched.
- Down ≥110 dp or ≥1800 px/s → close.
- Up ≥88 dp or ≤−1800 px/s → open.
- Otherwise the card animates back.
- Tap on the scrim closes; taps inside the card do not.
- `ZoomablePage` clamps 1–4× and bounds pan by the scaled page size; at ≤1.01× it snaps back.
- Text uses `verticalScroll`; the drag gesture is not attached to the body.

## 9. Lifecycle and resources

- The ViewModel survives configuration changes (`configChanges` also avoids recreation) and keys
  loads by `uri|mime|itemCount`.
- `onCleared` cancels the load job and recycles the current bitmap.
- PDF renderers and descriptors are closed in `finally` after every load.
- Converter output is deleted only when it is inside `cacheDir/converted_pdfs` (the converter owns
  that directory); the optional Office engine manages its own cache.
- Process death: the system re-delivers the original intent; the preview reloads. If the caller's
  grant is gone, the user sees the ACCESS state rather than a crash.

## 10. Why this shape

- **Activity, not overlay:** the supported Android way to sit over another app without
  `SYSTEM_ALERT_WINDOW`.
- **One card, existing engines:** no duplicate PDF/Office renderer, no fake text.
- **Forward when disabled:** preserves the previous behaviour exactly and keeps one chooser row.
- **Pure decision layer:** parsing, kinds, names, thresholds and error mapping are JVM-testable
  without Robolectric, matching this project's unit-test setup.
- **Bounded everything:** preview work must never be the reason a phone runs out of memory or
  storage.
