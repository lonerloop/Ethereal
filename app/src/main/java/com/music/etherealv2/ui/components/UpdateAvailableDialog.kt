package com.music.etherealv2.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halilibo.richtext.markdown.Markdown
import com.halilibo.richtext.ui.RichTextStyle
import com.halilibo.richtext.ui.material3.RichText
import com.music.etherealv2.BuildConfig
import com.music.etherealv2.R
import com.music.etherealv2.data.AppUpdateChecker
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.ui.components.backdrop.Backdrop
import com.music.etherealv2.ui.components.backdrop.backdrops.SnapshotBackdrop
import com.music.etherealv2.ui.player.additiveChrome
import com.music.etherealv2.ui.utils.containSheetGestures
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.roundToInt

/** UIAlertController's own metrics: fixed narrow width, 14pt corner, 44pt rows. */
internal val ALERT_WIDTH = 270.dp
internal val ALERT_CORNER = 14.dp
internal val ACTION_HEIGHT = 44.dp

/**
 * The dim behind alerts and overlays. Flat on purpose — the glass is the card,
 * and blurring the backdrop *behind* it leaves nothing for the glass to sample.
 */
internal val SCRIM_COLOR = Color.Black.copy(alpha = 0.28f)

private val SHEET_SHAPE = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val SHEET_MAX_WIDTH = 640.dp
private val SHEET_MAX_HEIGHT = 560.dp
private const val DISMISS_DRAG_FRACTION = 0.25f
private const val STILL_WAIT_MS = 150L
private val DOWNLOAD_ROW_HEIGHT = 5.dp
private val NOTES_MAX_HEIGHT = 200.dp

/**
 * Frosted glass bottom sheet for the built-in app updater.
 *
 * Uses the exact same glass surface pipeline as [IosMenuPopover] and the
 * player's drawers ([menuBackdropFrost] with Liquid Glass, [optimizedHazeEffect]
 * fallback, solid surface under Reduce dynamic blur), anchored at the bottom
 * with drag-down-to-dismiss and live check / download / install controls.
 */
@Composable
fun UpdateBottomSheet(
    checkState: AppUpdateChecker.CheckState,
    available: AppUpdateChecker.UpdateInfo?,
    hazeState: HazeState,
    backdrop: Backdrop?,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
    onDownload: (AppUpdateChecker.UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val downloadState by AppUpdateChecker.download.collectAsStateWithLifecycle()
    val colors = iosMenuColors()
    val plain by AppSettings.disableBlendEffects.collectAsStateWithLifecycle()

    var drag by remember { mutableFloatStateOf(0f) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    val offset by animateFloatAsState(
        targetValue = drag,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "updateSheetOffset",
    )
    val scrimAlpha = if (sheetHeight > 0) (1f - offset / sheetHeight).coerceIn(0f, 1f) else 1f
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val scrim = Color.Black.copy(alpha = (if (dark) 0.30f else 0.14f) * scrimAlpha)

    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(backdrop, reduceDynamicBlur) {
        if (!shown) {
            awaitBackdropSnapshot(backdrop, reduceDynamicBlur)
            shown = true
        }
    }

    val dismissOnRelease: () -> Unit = {
        if (sheetHeight > 0 && drag > sheetHeight * DISMISS_DRAG_FRACTION) onDismiss() else drag = 0f
    }
    val drawerScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (drag <= 0f || available.y >= 0f) return Offset.Zero
                val used = available.y.coerceAtLeast(-drag)
                drag += used
                return Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) drag += available.y
                if (drag > 0f && available.y < 0f) {
                    val used = available.y.coerceAtLeast(-drag)
                    drag += used
                    return Offset(0f, used)
                }
                return available
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag <= 0f) return Velocity.Zero
                dismissOnRelease()
                return available
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
        }
    }

    val panelSurface = frostedPanelModifier(
        shape = SHEET_SHAPE,
        colors = colors,
        hazeState = hazeState,
        backdrop = backdrop,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .containSheetGestures()
            .background(scrim)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = shown,
            enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it },
            exit = slideOutVertically(tween(180)) { it },
        ) {
            Box(
                modifier = Modifier
                    .heightIn(max = SHEET_MAX_HEIGHT)
                    .widthIn(max = SHEET_MAX_WIDTH)
                    .fillMaxWidth()
                    .onSizeChanged { sheetHeight = it.height }
                    .offset { IntOffset(0, offset.roundToInt()) }
                    .then(panelSurface)
                    .clip(SHEET_SHAPE)
                    .border(0.5.dp, colors.rim, SHEET_SHAPE)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {},
                    )
                    .nestedScroll(drawerScroll)
                    .pointerInput(sheetHeight) {
                        detectVerticalDragGestures(
                            onDragEnd = dismissOnRelease,
                            onDragCancel = { drag = 0f },
                        ) { _, delta ->
                            drag = (drag + delta).coerceAtLeast(0f)
                        }
                    },
            ) {
                Column(
                    modifier = Modifier
                        .then(
                            if (dark && !plain && !reduceDynamicBlur) {
                                Modifier.additiveChrome(true)
                            } else {
                                Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            },
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp)
                        .padding(top = 10.dp, bottom = 20.dp),
                ) {
                // Drag handle
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 14.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(colors.label.copy(alpha = 0.24f)),
                )

                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_logo),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .height(22.dp)
                                .aspectRatio(340f / 390f),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.software_update),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.current_version_label, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (available != null) {
                    UpdateAvailableBody(
                        update = available,
                        downloadState = downloadState,
                        colors = colors,
                        onDownload = { onDownload(available) },
                        onCancelDownload = onCancelDownload,
                        onInstall = onInstall,
                        onDismiss = onDismiss,
                    )
                } else {
                    NoUpdateBody(
                        checkState = checkState,
                        colors = colors,
                        onCheckAgain = onCheckAgain,
                        onDismiss = onDismiss,
                    )
                }
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableBody(
    update: AppUpdateChecker.UpdateInfo,
    downloadState: AppUpdateChecker.DownloadState,
    colors: IosMenuColors,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = "v${BuildConfig.VERSION_NAME} → v${update.version}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        update.apkSize?.takeIf { it > 0 }?.let { bytes ->
            Text(
                text = formatMegabytes(bytes),
                style = MaterialTheme.typography.labelMedium,
                color = colors.secondaryLabel,
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    Text(
        text = when (downloadState) {
            is AppUpdateChecker.DownloadState.Downloading -> {
                val pct = (downloadState.fraction * 100f).roundToInt().coerceIn(0, 100)
                if (downloadState.fraction > 0f) {
                    stringResource(R.string.downloading_percent, pct)
                } else {
                    stringResource(R.string.update_downloading_body, update.version)
                }
            }
            is AppUpdateChecker.DownloadState.Ready -> stringResource(R.string.update_ready_body, update.version)
            is AppUpdateChecker.DownloadState.Failed -> stringResource(R.string.update_failed_body, update.version)
            else -> stringResource(R.string.update_available_body, update.version)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = colors.label,
    )

    val downloading = downloadState as? AppUpdateChecker.DownloadState.Downloading
    if (downloading != null || downloadState is AppUpdateChecker.DownloadState.Failed) {
        Box(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .height(DOWNLOAD_ROW_HEIGHT)
                .clip(CircleShape)
                .background(colors.label.copy(alpha = 0.14f)),
        ) {
            if (downloading != null && downloading.fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(downloading.fraction)
                        .height(DOWNLOAD_ROW_HEIGHT)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }

    if (downloadState is AppUpdateChecker.DownloadState.Failed) {
        Text(
            text = downloadState.message,
            modifier = Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    if (!update.notes.isNullOrBlank()) {
        RoundedHorizontalDivider(
            modifier = Modifier.padding(top = 14.dp),
            startIndent = 0.dp,
            endIndent = 0.dp,
            color = colors.separator,
        )
        Text(
            text = stringResource(R.string.whats_new),
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colors.secondaryLabel,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = NOTES_MAX_HEIGHT)
                .verticalScroll(rememberScrollState()),
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.label) {
                RichText(style = RichTextStyle.Default) {
                    Markdown(update.notes)
                }
            }
        }
    }

    Spacer(Modifier.height(18.dp))

    when (downloadState) {
        is AppUpdateChecker.DownloadState.Downloading -> {
            SheetOutlinedButton(
                label = stringResource(R.string.cancel),
                colors = colors,
                height = 48.dp,
                onClick = onCancelDownload,
            )
        }
        is AppUpdateChecker.DownloadState.Ready -> {
            SheetActionPair(
                primaryLabel = stringResource(R.string.install_now),
                onPrimary = onInstall,
                secondaryLabel = stringResource(R.string.later),
                onSecondary = onDismiss,
                colors = colors,
            )
        }
        is AppUpdateChecker.DownloadState.Failed -> {
            SheetActionPair(
                primaryLabel = stringResource(R.string.try_again),
                onPrimary = onDownload,
                colors = colors,
            )
        }
        else -> {
            SheetActionPair(
                primaryLabel = stringResource(R.string.download_now),
                onPrimary = onDownload,
                secondaryLabel = stringResource(R.string.remind_me_later),
                onSecondary = onDismiss,
                colors = colors,
            )
        }
    }
}

@Composable
private fun NoUpdateBody(
    checkState: AppUpdateChecker.CheckState,
    colors: IosMenuColors,
    onCheckAgain: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (checkState) {
        AppUpdateChecker.CheckState.Checking -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.update_checking_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.label,
                )
            }
            Spacer(Modifier.height(18.dp))
            SheetOutlinedButton(
                label = stringResource(R.string.cancel),
                colors = colors,
                height = 48.dp,
                onClick = onDismiss,
            )
        }
        is AppUpdateChecker.CheckState.Failed -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.update_check_failed_body),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.label,
                )
            }
            Text(
                text = checkState.message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryLabel,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(18.dp))
            SheetActionPair(
                primaryLabel = stringResource(R.string.try_again),
                onPrimary = onCheckAgain,
                colors = colors,
            )
        }
        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.update_up_to_date_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                )
            }
            Text(
                text = stringResource(R.string.update_up_to_date_body, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryLabel,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(18.dp))
            SheetActionPair(
                primaryLabel = stringResource(R.string.check_again),
                onPrimary = onCheckAgain,
                colors = colors,
            )
        }
    }
}

internal suspend fun awaitBackdropSnapshot(backdrop: Backdrop?, reduceDynamicBlur: Boolean) {
    withFrameNanos { }
    withFrameNanos { }
    (backdrop as? SnapshotBackdrop)?.takeIf {
        isGlassSupported() && !reduceDynamicBlur
    }?.let { still ->
        withTimeoutOrNull(STILL_WAIT_MS) { snapshotFlow { still.hasStill }.first { it } }
    }
}

@Composable
internal fun frostedPanelModifier(
    shape: Shape,
    colors: IosMenuColors,
    hazeState: HazeState,
    backdrop: Backdrop?,
): Modifier {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val plain by AppSettings.disableBlendEffects.collectAsStateWithLifecycle()
    val blurs = !reduceDynamicBlur
    val backdropFrost = blurs && backdrop != null && isGlassSupported()
    val hazeFrost = blurs && !backdropFrost
    val glassFill = if (backdropFrost || hazeFrost) {
        colors.fill.copy(alpha = if (!colors.dark) 0.72f else if (plain) 0.80f else 0.60f)
    } else {
        colors.fill
    }
    return when {
        hazeFrost -> Modifier
            .iosMenuShadow(shape)
            .clip(shape)
            .optimizedHazeEffect(state = hazeState, style = menuFrost(colors.fill, alpha = glassFill.alpha))
        backdropFrost && backdrop != null -> Modifier
            .iosMenuShadow(shape)
            .menuBackdropFrost(backdrop, shape, glassFill)
        else -> Modifier
            .iosMenuShadow(shape)
            .clip(shape)
            .background(glassFill)
    }
}

@Composable
internal fun SheetActionPair(
    primaryLabel: String,
    onPrimary: () -> Unit,
    colors: IosMenuColors,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    primaryEnabled: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val primaryInteraction = remember { MutableInteractionSource() }
        Button(
            onClick = onPrimary,
            enabled = primaryEnabled,
            interactionSource = primaryInteraction,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pressScale(primaryInteraction, enabled = primaryEnabled),
        ) {
            Text(primaryLabel, fontWeight = FontWeight.SemiBold)
        }
        if (secondaryLabel != null && onSecondary != null) {
            SheetOutlinedButton(
                label = secondaryLabel,
                colors = colors,
                onClick = onSecondary,
            )
        }
    }
}

@Composable
internal fun SheetOutlinedButton(
    label: String,
    colors: IosMenuColors,
    height: Dp = 46.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .pressScale(interaction),
    ) {
        Text(label, color = colors.label)
    }
}

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

/**
 * Full-bleed action row. Tinted rather than filled, so the two read as equals
 * in weight and only the font differentiates the default action — the alert's
 * whole point is that neither choice is a trap.
 *
 * [destructive] is the one exception to that: an action that deletes something
 * is red in this lineage, because the point there *is* to break the symmetry.
 * It stays a plain row rather than a filled button, so it reads as a warning
 * and not as the thing to press.
 */
@Composable
internal fun AlertAction(
    label: String,
    emphasised: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ACTION_HEIGHT)
            .pressScale(interactionSource, enabled = enabled)
            // iOS washes the whole row instead of drawing a ripple inside it.
            .background(
                if (pressed) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f) else Color.Transparent,
            )
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 17.sp,
                fontWeight = if (emphasised) FontWeight.W600 else FontWeight.W400,
            ),
            color = (if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                .copy(alpha = if (enabled) 1f else 0.4f),
        )
    }
}

/** Hairline separator — [HorizontalDivider][androidx.compose.material3.HorizontalDivider]'s 1dp reads as a bar at this scale. */
@Composable
internal fun AlertRule(modifier: Modifier = Modifier) {
    RoundedHorizontalDivider(
        modifier = modifier,
        startIndent = 16.dp,
        endIndent = 16.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
    )
}
