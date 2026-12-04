package com.hmx.pdf.preview

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.theme.LiquidGlassColors
import kotlinx.coroutines.launch

/**
 * The floating Quick Preview card. Deliberately a normal Compose screen inside a translucent
 * Activity: the app that opened the file stays visible behind it, and there is no overlay
 * permission, no system alert window and no service.
 *
 * Design language follows HMXPDF: continuous rounded surfaces, the system accent palette, bold
 * section titles, and a single vivid Open pill. The card is opaque on purpose — an app cannot
 * sample another app's pixels — while the scrim around it dims the caller.
 */
@Composable
fun QuickPreviewScreen(
    state: PreviewState,
    isDark: Boolean,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenWith: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val appear = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    var menuOpen by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }

    val closeLabel = stringResource(R.string.quick_preview_close)
    val moreLabel = stringResource(R.string.quick_preview_more)

    fun close() {
        if (leaving) return
        leaving = true
        scope.launch {
            drag.animateTo(with(density) { 520.dp.toPx() }, tween(180, easing = FastOutSlowInEasing))
            appear.animateTo(0f, tween(150, easing = FastOutSlowInEasing))
            onClose()
        }
    }

    fun open() {
        if (leaving) return
        leaving = true
        scope.launch {
            drag.animateTo(with(density) { (-260).dp.toPx() }, tween(170, easing = FastOutSlowInEasing))
            appear.animateTo(0f, tween(140, easing = FastOutSlowInEasing))
            onOpen()
        }
    }

    LaunchedEffect(Unit) {
        appear.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
    }

    BackHandler(onBack = ::close)

    val ink = LiquidGlassColors.text(isDark)
    val sub = LiquidGlassColors.secondary(isDark)
    val accent = LiquidGlassColors.Blue

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = if (isDark) 0.50f else 0.32f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { close() }
        )

        Box(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val shape = RoundedCornerShape(30.dp)
            val cardTop = if (isDark) Color(0xFF202024) else Color(0xF7FFFFFF)
            val cardBottom = if (isDark) Color(0xFF171719) else Color(0xF2F2F2F7)
            val border = if (isDark) Color.White.copy(0.10f) else Color.White.copy(0.72f)

            Box(
                Modifier
                    .widthIn(max = 640.dp)
                    .heightIn(max = 720.dp)
                    .fillMaxWidth(0.94f)
                    .fillMaxHeight(0.76f)
                    .graphicsLayer {
                        translationY = drag.value + (1f - appear.value) * size.height.toFloat()
                        alpha = appear.value.coerceIn(0f, 1f)
                        val pull = (-drag.value / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        scaleX = 1f + pull * 0.02f
                        scaleY = 1f + pull * 0.02f
                    }
                    .shadow(26.dp, shape, clip = false)
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(cardTop, cardBottom)))
                    .border(1.dp, border, shape)
            ) {
                Column(Modifier.fillMaxSize()) {
                    Header(
                        state = state,
                        isDark = isDark,
                        ink = ink,
                        sub = sub,
                        closeLabel = closeLabel,
                        moreLabel = moreLabel,
                        showMore = state is PreviewState.Ready,
                        menuOpen = menuOpen,
                        onMenuOpenChange = { menuOpen = it },
                        onDrag = { delta ->
                            scope.launch {
                                val limitDown = with(density) { 360.dp.toPx() }
                                val limitUp = with(density) { 220.dp.toPx() }
                                drag.snapTo((drag.value + delta).coerceIn(-limitUp, limitDown))
                            }
                        },
                        onDragEnd = {
                            when (PreviewDrag.outcome(drag.value, density.density)) {
                                PreviewDragOutcome.CLOSE -> close()
                                PreviewDragOutcome.OPEN -> open()
                                PreviewDragOutcome.NONE -> scope.launch {
                                    drag.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
                                }
                            }
                        },
                        onClose = ::close,
                        onShare = { menuOpen = false; onShare() },
                        onSave = { menuOpen = false; onSave() },
                        onOpenWith = { menuOpen = false; onOpenWith() }
                    )

                    AnimatedContent(
                        targetState = state,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        transitionSpec = {
                            fadeIn(tween(180, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(120, easing = FastOutSlowInEasing))
                        },
                        label = "previewContent"
                    ) { current ->
                        PreviewBody(
                            state = current,
                            isDark = isDark,
                            ink = ink,
                            sub = sub,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Footer(
                        showMore = state is PreviewState.Ready,
                        ink = ink,
                        sub = sub,
                        accent = accent,
                        moreLabel = moreLabel,
                        onMore = { menuOpen = true },
                        onOpen = ::open
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(
    state: PreviewState,
    isDark: Boolean,
    ink: Color,
    sub: Color,
    closeLabel: String,
    moreLabel: String,
    showMore: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenWith: () -> Unit
) {
    val glyph = glyphFor(state)
    val typeLabel = typeLabelFor(state)
    val sizeLabel = formatPreviewSize(state.sizeBytes)

    Column(
        Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        onDrag(amount)
                    },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd
                )
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .width(38.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(sub.copy(alpha = 0.30f))
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 10.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TypeGlyph(glyph.icon, glyph.color, isDark)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = state.name ?: stringResource(R.string.quick_preview_loading),
                    style = TextStyle(ink, 16.sp, FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = metaLine(state, typeLabel, sizeLabel),
                    style = TextStyle(sub, 12.sp, FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))

            if (showMore) {
                Box {
                    RoundIcon(
                        icon = Icons.Rounded.MoreVert,
                        label = moreLabel,
                        tint = ink,
                        surface = sub.copy(alpha = 0.12f),
                        onClick = { onMenuOpenChange(true) }
                    )
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { onMenuOpenChange(false) },
                        containerColor = if (isDark) Color(0xFF2A2A2E) else Color(0xFFFFFFFF),
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 14.dp
                    ) {
                        MenuRow(
                            icon = Icons.Rounded.Share,
                            text = stringResource(R.string.quick_preview_share),
                            ink = ink,
                            onClick = onShare
                        )
                        MenuRow(
                            icon = Icons.Rounded.Download,
                            text = stringResource(R.string.quick_preview_save_downloads),
                            ink = ink,
                            onClick = onSave
                        )
                        MenuRow(
                            icon = Icons.Rounded.OpenInNew,
                            text = stringResource(R.string.quick_preview_open_with),
                            ink = ink,
                            onClick = onOpenWith
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
            }

            RoundIcon(
                icon = Icons.Rounded.Close,
                label = closeLabel,
                tint = ink,
                surface = sub.copy(alpha = 0.12f),
                onClick = onClose
            )
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(sub.copy(alpha = 0.14f))
        )
    }
}

@Composable
private fun PreviewBody(
    state: PreviewState,
    isDark: Boolean,
    ink: Color,
    sub: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        when (state) {
            is PreviewState.Loading -> LoadingBody(sub)
            is PreviewState.Ready -> {
                when {
                    state.bitmap != null -> ZoomablePage(state.bitmap, state.name)
                    state.text != null -> TextBody(state.text, state.textTruncated, isDark, ink, sub)
                    else -> LoadingBody(sub)
                }
            }
            is PreviewState.Problem -> ProblemBody(state.kind, ink, sub)
        }
    }
}

@Composable
private fun LoadingBody(sub: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(30.dp),
            color = LiquidGlassColors.Blue,
            strokeWidth = 3.dp
        )
        BasicText(
            stringResource(R.string.quick_preview_loading),
            style = TextStyle(sub, 13.sp, FontWeight.Medium)
        )
    }
}

@Composable
private fun ZoomablePage(bitmap: android.graphics.Bitmap, name: String) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val pageShape = RoundedCornerShape(16.dp)

    Box(
        Modifier
            .fillMaxSize()
            .clip(pageShape)
            .background(Color(0xFFFFFFFF))
            .border(1.dp, Color.Black.copy(0.08f), pageShape)
            .pointerInput(bitmap) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 4f)
                    if (next <= 1.01f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        val maxX = size.width * (next - 1f) / 2f
                        val maxY = size.height * (next - 1f) / 2f
                        scale = next
                        offset = Offset(
                            (offset.x + pan.x).coerceIn(-maxX, maxX),
                            (offset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = image,
            contentDescription = name,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun TextBody(
    text: String,
    truncated: Boolean,
    isDark: Boolean,
    ink: Color,
    sub: Color
) {
    val pageShape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxSize()
            .clip(pageShape)
            .background(if (isDark) Color(0xFF0E0E10) else Color(0xFFFFFFFF))
            .border(1.dp, Color.Black.copy(if (isDark) 0.0f else 0.08f), pageShape)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        BasicText(
            text = text,
            style = TextStyle(color = ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        )
        if (truncated) {
            Spacer(Modifier.height(14.dp))
            BasicText(
                stringResource(R.string.quick_preview_text_truncated),
                style = TextStyle(sub, 11.sp, FontWeight.Medium)
            )
        }
    }
}

@Composable
private fun ProblemBody(kind: PreviewFailureKind, ink: Color, sub: Color) {
    val icon = when (kind) {
        PreviewFailureKind.PASSWORD -> Icons.Rounded.Lock
        PreviewFailureKind.ACCESS -> Icons.Rounded.FolderOff
        PreviewFailureKind.TOO_LARGE -> Icons.Rounded.Memory
        PreviewFailureKind.UNSUPPORTED -> Icons.Rounded.VisibilityOff
        PreviewFailureKind.CORRUPT, PreviewFailureKind.OTHER -> Icons.Rounded.ErrorOutline
    }
    val title = when (kind) {
        PreviewFailureKind.PASSWORD -> stringResource(R.string.quick_preview_password_title)
        PreviewFailureKind.ACCESS -> stringResource(R.string.quick_preview_access_title)
        PreviewFailureKind.TOO_LARGE -> stringResource(R.string.quick_preview_too_large_title)
        PreviewFailureKind.UNSUPPORTED -> stringResource(R.string.quick_preview_unsupported_title)
        PreviewFailureKind.CORRUPT -> stringResource(R.string.quick_preview_corrupt_title)
        PreviewFailureKind.OTHER -> stringResource(R.string.quick_preview_error_title)
    }
    val body = when (kind) {
        PreviewFailureKind.PASSWORD -> stringResource(R.string.quick_preview_password_body)
        PreviewFailureKind.ACCESS -> stringResource(R.string.quick_preview_access_body)
        PreviewFailureKind.TOO_LARGE -> stringResource(R.string.quick_preview_too_large_body)
        PreviewFailureKind.UNSUPPORTED -> stringResource(R.string.quick_preview_unsupported_body)
        PreviewFailureKind.CORRUPT -> stringResource(R.string.quick_preview_corrupt_body)
        PreviewFailureKind.OTHER -> stringResource(R.string.quick_preview_error_body)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Icon(icon, contentDescription = null, tint = sub, modifier = Modifier.size(38.dp))
        BasicText(
            title,
            style = TextStyle(ink, 16.sp, FontWeight.SemiBold, textAlign = TextAlign.Center)
        )
        BasicText(
            body,
            style = TextStyle(sub, 13.sp, textAlign = TextAlign.Center)
        )
    }
}

@Composable
private fun Footer(
    showMore: Boolean,
    ink: Color,
    sub: Color,
    accent: Color,
    moreLabel: String,
    onMore: () -> Unit,
    onOpen: () -> Unit
) {
    val openLabel = stringResource(R.string.quick_preview_open)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showMore) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(sub.copy(alpha = 0.12f))
                    .border(1.dp, sub.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onMore
                    )
                    .semantics { contentDescription = moreLabel },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            }
        }

        Box(
            Modifier
                .weight(1f)
                .height(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(accent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onOpen
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                BasicText(openLabel, style = TextStyle(Color.White, 15.sp, FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun TypeGlyph(icon: ImageVector, color: Color, isDark: Boolean) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = if (isDark) 0.22f else 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun RoundIcon(
    icon: ImageVector,
    label: String,
    tint: Color,
    surface: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(surface)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics {
                contentDescription = label
                role = Role.Button
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun MenuRow(
    icon: ImageVector,
    text: String,
    ink: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { BasicText(text, style = TextStyle(ink, 14.sp, FontWeight.Medium)) },
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(19.dp)) }
    )
}

private data class Glyph(val icon: ImageVector, val color: Color)

private fun glyphFor(state: PreviewState): Glyph = when (state) {
    is PreviewState.Ready -> when (state.kind) {
        PreviewKind.PDF -> Glyph(Icons.Rounded.PictureAsPdf, LiquidGlassColors.Red)
        PreviewKind.IMAGE -> Glyph(Icons.Rounded.Photo, LiquidGlassColors.Purple)
        PreviewKind.TEXT -> Glyph(Icons.Rounded.TextSnippet, LiquidGlassColors.Teal)
        PreviewKind.OFFICE -> Glyph(Icons.Rounded.Description, LiquidGlassColors.Blue)
        PreviewKind.UNSUPPORTED -> Glyph(Icons.Rounded.InsertDriveFile, LiquidGlassColors.Orange)
    }
    is PreviewState.Problem -> when (state.kind) {
        PreviewFailureKind.PASSWORD -> Glyph(Icons.Rounded.Lock, LiquidGlassColors.Orange)
        PreviewFailureKind.ACCESS -> Glyph(Icons.Rounded.FolderOff, LiquidGlassColors.Orange)
        PreviewFailureKind.TOO_LARGE -> Glyph(Icons.Rounded.Memory, LiquidGlassColors.Purple)
        PreviewFailureKind.UNSUPPORTED -> Glyph(Icons.Rounded.VisibilityOff, LiquidGlassColors.Orange)
        PreviewFailureKind.CORRUPT, PreviewFailureKind.OTHER ->
            Glyph(Icons.Rounded.ErrorOutline, LiquidGlassColors.Red)
    }
    is PreviewState.Loading -> Glyph(Icons.Rounded.Description, LiquidGlassColors.Blue)
}

@Composable
private fun typeLabelFor(state: PreviewState): String = when (state) {
    is PreviewState.Ready -> when (state.kind) {
        PreviewKind.PDF -> stringResource(R.string.quick_preview_type_pdf)
        PreviewKind.IMAGE -> stringResource(R.string.quick_preview_type_image)
        PreviewKind.TEXT -> stringResource(R.string.quick_preview_type_text)
        PreviewKind.OFFICE -> stringResource(R.string.quick_preview_type_document)
        PreviewKind.UNSUPPORTED -> stringResource(R.string.quick_preview_type_document)
    }
    is PreviewState.Problem -> stringResource(R.string.quick_preview_type_document)
    is PreviewState.Loading -> stringResource(R.string.quick_preview_loading)
}

@Composable
private fun metaLine(state: PreviewState, typeLabel: String, sizeLabel: String?): String {
    val parts = ArrayList<String>(3)
    parts += typeLabel
    if (state is PreviewState.Ready) {
        val pages = state.pageCount
        if (pages != null && pages > 0) {
            parts += stringResource(R.string.quick_preview_pages, pages)
        }
        if (state.kind == PreviewKind.IMAGE && state.imageWidth > 0 && state.imageHeight > 0) {
            parts += "${state.imageWidth} × ${state.imageHeight}"
        }
    }
    parts += sizeLabel ?: stringResource(R.string.quick_preview_size_unknown)
    return parts.joinToString(" • ")
}
