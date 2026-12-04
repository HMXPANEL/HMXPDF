package com.hmx.pdf.preview

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.hmx.pdf.DocumentActivity
import com.hmx.pdf.R
import com.hmx.pdf.data.repository.AppSettingsManager
import com.hmx.pdf.data.repository.OnboardingManager
import com.hmx.pdf.ui.theme.LocalIsDarkMode
import com.hmx.pdf.ui.utils.LocaleHelper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The floating Quick Preview.
 *
 * This is an ordinary translucent Activity — not an overlay, not a floating window and not a
 * service. It receives the document intent the app used to route straight to [DocumentActivity],
 * draws a compact card over the calling app, and hands the file to the full document experience
 * when the user taps Open. When the setting is off it forwards the intent immediately, so the
 * app's previous behaviour is preserved exactly.
 *
 * No new permissions are needed. The document is read through the URI grant the caller already
 * gave HMXPDF; Share / Open with stream a temporary copy into the FileProvider area so the grant
 * is not lost across apps; Save to Downloads never touches the original.
 */
class QuickPreviewActivity : ComponentActivity() {

    private val viewModel: QuickPreviewViewModel by viewModels()
    private var request: PreviewRequest? = null

    /**
     * Public Downloads is only writable without MediaStore on Android 7–9. The permission is
     * already declared in the manifest for exactly this case, so ask only when the user actually
     * taps Save there; newer devices never see a permission prompt.
     */
    private val writeStorage = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) persistCurrent() else toast(R.string.quick_preview_save_failed)
    }

    /** Match the language the rest of HMXPDF is using; this Activity does not subclass MainActivity. */
    override fun attachBaseContext(newBase: Context) {
        val language = OnboardingManager.getSelectedLocale(newBase)
        super.attachBaseContext(LocaleHelper.getLocalizedContext(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val parsed = parseIntent()
        if (parsed !is PreviewIntentResult.Accepted) {
            // Nothing previewable was handed over. Never leave an empty translucent window behind.
            finishQuietly()
            return
        }
        val accepted = parsed.request
        request = accepted

        if (!AppSettingsManager.getQuickPreviewEnabled(this)) {
            launchFull(animate = false)
            return
        }

        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            enableBlurBehindWhenAvailable()
        }

        setContent {
            val themeMode = remember { AppSettingsManager.getThemeMode(this@QuickPreviewActivity) }
            val isDark = when (themeMode) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }
            val state by viewModel.state.collectAsState()

            CompositionLocalProvider(LocalIsDarkMode provides isDark) {
                MaterialTheme {
                    QuickPreviewScreen(
                        state = state,
                        isDark = isDark,
                        onClose = { finishQuietly() },
                        onOpen = { launchFull(animate = true) },
                        onShare = ::shareCurrent,
                        onSave = ::saveCurrent,
                        onOpenWith = ::openWithCurrent
                    )
                }
            }
        }

        viewModel.load(accepted)
    }

    // ── Intent handling ───────────────────────────────────────────────────────

    private fun parseIntent(): PreviewIntentResult {
        val stream: Uri? = IntentCompat.getParcelableExtra(
            intent,
            Intent.EXTRA_STREAM,
            Uri::class.java
        )
        val streams: List<Uri>? = IntentCompat.getParcelableArrayListExtra(
            intent,
            Intent.EXTRA_STREAM,
            Uri::class.java
        )
        return PreviewIntentParser.parse(
            action = intent.action,
            data = intent.dataString,
            stream = stream?.toString(),
            streams = streams?.map(Uri::toString),
            mimeType = intent.type
        )
    }

    /**
     * Open the single previewed file in the existing full-document window. The new-document flags
     * give the viewer the same own-window/Recents behaviour the old direct launch had, and the
     * explicit ClipData carries the read grant forward so it outlives this preview.
     */
    private fun launchFull(animate: Boolean) {
        val accepted = request ?: run {
            finishQuietly()
            return
        }
        val ready = viewModel.state.value as? PreviewState.Ready
        val source = Uri.parse(accepted.uri)
        // Only claim a name/type we actually resolved. If the provider gave neither, leaving the
        // type unset is what preserves the old direct-open behaviour: MainActivity accepts a
        // typeless document intent and lets the viewer resolve it, whereas a guessed
        // "application/octet-stream" would make it look unsupported and drop the user on Home.
        val displayName = (ready?.name ?: accepted.nameHint)
            ?.let { PreviewFileNames.sanitize(it, "document") }
        val mime = ready?.mimeType
            ?.takeIf { it.isNotBlank() && it != "*/*" && !it.equals("application/octet-stream", ignoreCase = true) }
            ?: accepted.mimeType

        // Build a single-document intent instead of copying the original: SEND_MULTIPLE carries a
        // list the full viewer does not read, and a SEND intent often has no ClipData at all. A
        // fresh ClipData is what lets the system hand the caller's temporary read grant to the
        // full viewer's own activity record, so it survives this preview finishing.
        val target = Intent(Intent.ACTION_VIEW)
            .setClass(this, DocumentActivity::class.java)
            .apply {
                // setData/setType each clear the other, so set both together only when the type is
                // a real, specific one.
                if (mime != null) setDataAndType(source, mime) else setData(source)
                clipData = ClipData.newRawUri(displayName ?: "document", source)
                if (displayName != null) putExtra(Intent.EXTRA_TITLE, displayName)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

        val options = if (animate) {
            runCatching {
                ActivityOptions.makeCustomAnimation(
                    this,
                    R.anim.preview_open_enter,
                    R.anim.preview_open_exit
                ).toBundle()
            }.getOrNull()
        } else {
            null
        }

        val started = runCatching {
            if (options != null) startActivity(target, options) else startActivity(target)
        }.isSuccess || runCatching { startActivity(target) }.isSuccess

        if (!started) {
            toast(R.string.quick_preview_open_failed)
            finishQuietly()
            return
        }

        if (animate) {
            // Do not override the custom enter animation here: it is the visual hand-off from the
            // card to the full document window.
            finish()
        } else {
            finishQuietly()
        }
    }

    // ── Menu actions ──────────────────────────────────────────────────────────

    private fun shareCurrent() {
        val ready = viewModel.state.value as? PreviewState.Ready ?: return
        lifecycleScope.launch {
            val copy = cacheCopy(ready)
            if (copy == null) {
                toast(R.string.quick_preview_share_unavailable)
                return@launch
            }
            val uri = runCatching { fileProviderUri(copy) }.getOrNull()
            if (uri == null) {
                toast(R.string.quick_preview_share_unavailable)
                return@launch
            }
            val mime = mimeOf(ready)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(contentResolver, ready.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, getString(R.string.quick_preview_share))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { startActivity(chooser) }
                .onFailure { toast(R.string.quick_preview_share_unavailable) }
        }
    }

    private fun saveCurrent() {
        if (viewModel.state.value !is PreviewState.Ready) return
        if (request?.uri == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            writeStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        persistCurrent()
    }

    private fun persistCurrent() {
        val ready = viewModel.state.value as? PreviewState.Ready ?: return
        val source = request?.uri?.let(Uri::parse) ?: return
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                PreviewDownloads.save(this@QuickPreviewActivity, source, ready.name, ready.mimeType)
            }
            toast(if (saved) R.string.quick_preview_saved else R.string.quick_preview_save_failed)
        }
    }

    private fun openWithCurrent() {
        val ready = viewModel.state.value as? PreviewState.Ready ?: return
        lifecycleScope.launch {
            val copy = cacheCopy(ready)
            if (copy == null) {
                toast(R.string.quick_preview_share_unavailable)
                return@launch
            }
            val uri = runCatching { fileProviderUri(copy) }.getOrNull()
            if (uri == null) {
                toast(R.string.quick_preview_share_unavailable)
                return@launch
            }
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeOf(ready))
                clipData = ClipData.newUri(contentResolver, ready.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(view, getString(R.string.quick_preview_open_with))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { startActivity(chooser) }
                .onFailure { toast(R.string.quick_preview_share_unavailable) }
        }
    }

    private suspend fun cacheCopy(ready: PreviewState.Ready): File? =
        withContext(Dispatchers.IO) {
            val source = request?.uri?.let(Uri::parse) ?: return@withContext null
            runCatching {
                val input = contentResolver.openInputStream(source) ?: return@runCatching null
                PreviewShare.copyToCache(cacheDir, input, ready.name)
            }.getOrNull()
        }

    private fun fileProviderUri(file: File): Uri =
        FileProvider.getUriForFile(this, "$packageName.provider", file)

    private fun mimeOf(ready: PreviewState.Ready): String =
        ready.mimeType?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: PreviewFileNames.mimeForName(ready.name, null)
            ?: "application/octet-stream"

    // ── Window polish ─────────────────────────────────────────────────────────

    /**
     * Cross-window blur is best-effort: Android 12+ only, and the system may disable it (battery
     * saver, unsupported launcher). The card is fully usable when the blur is unavailable.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun enableBlurBehindWhenAvailable() {
        val manager = getSystemService(WindowManager::class.java) ?: return
        if (!manager.isCrossWindowBlurEnabled) return
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        val attributes = window.attributes
        runCatching { attributes.blurBehindRadius = 48 }
        window.attributes = attributes
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
    }

    private fun finishQuietly() {
        // The transition override has to be set before finish(), otherwise the system has already
        // chosen the closing animation and the caller sees a flash.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        finish()
    }

    private fun toast(resId: Int) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
    }
}
