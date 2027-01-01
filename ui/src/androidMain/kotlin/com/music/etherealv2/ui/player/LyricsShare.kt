package com.music.etherealv2.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.etherealv2.data.lyrics.LyricLine
import com.music.etherealv2.data.model.Song
import com.music.etherealv2.sharedui.resources.Res
import com.music.etherealv2.sharedui.resources.cancel
import com.music.etherealv2.sharedui.resources.lyrics_share_pick_limit
import com.music.etherealv2.sharedui.resources.share
import com.music.etherealv2.ui.haptics.Haptic
import com.music.etherealv2.ui.haptics.Haptics
import com.music.etherealv2.ui.haptics.rememberHaptics
import org.jetbrains.compose.resources.stringResource

data class LyricsShareLine(
    val text: String,
    val subText: String?,
    val isGap: Boolean = false,

    val startMs: Long? = null,
    val endMs: Long? = null,

    val timing: LyricLine? = null,
)

data class LyricsShareRequest(
    val song: Song,

    val artworkUrl: String?,
    val lines: List<LyricsShareLine>,

    val backdrop: ImageBitmap? = null,
)

const val SHARE_CARD_CHAR_BUDGET = 250

fun fitsOnCard(taken: Int, text: String?): Boolean =
    taken + (text?.length ?: 0) <= SHARE_CARD_CHAR_BUDGET

val lyricsShareAvailable: Boolean
    get() = PlayerPlatform.host.lyricsShareAvailable

internal class LyricsPicker(

    val picking: Boolean,

    val picks: Set<Int>,

    val overBudget: Boolean,

    val pick: (Int) -> Unit,

    val toggle: (Int) -> Unit,
    val cancel: () -> Unit,

    val share: () -> Unit,

    val beginPicking: () -> Unit,
)

@Composable
internal fun rememberLyricsPicker(
    song: Song,

    lines: List<LyricLine>?,

    subLines: List<LyricLine>?,
    artworkUrl: String?,
    haptics: Haptics,

    onCard: (LyricsShareRequest) -> Unit,
): LyricsPicker {

    val cardFullMessage = stringResource(Res.string.lyrics_share_pick_limit)

    var picking by remember { mutableStateOf(false) }
    var picks by remember { mutableStateOf<Set<Int>>(emptySet()) }

    var overBudget by remember { mutableStateOf(false) }

    LaunchedEffect(song.videoId, lines) {
        picking = false
        picks = emptySet()
        overBudget = false
    }

    val usedChars: () -> Int = {
        picks.sumOf { index -> lines.orEmpty().getOrNull(index)?.text?.length ?: 0 }
    }
    val toggle: (Int) -> Unit = { index ->
        val text = lines.orEmpty().getOrNull(index)?.text
        when {
            index in picks -> {
                picks = picks - index
                overBudget = false
            }

            fitsOnCard(usedChars(), text) -> {
                picks = picks + index
                overBudget = false
            }

            else -> {
                overBudget = true
                PlayerPlatform.host.showMessage(cardFullMessage)
            }
        }
    }

    val pick: (Int) -> Unit = { index ->
        if (picking) {
            toggle(index)
        } else {
            haptics.play(Haptic.Select)
            picking = true
            picks = emptySet()
            overBudget = false

            toggle(index)
        }
    }
    val cancel: () -> Unit = {
        picking = false
        picks = emptySet()
        overBudget = false
    }

    val beginPicking: () -> Unit = {
        if (!picking) {
            haptics.play(Haptic.Select)
            picking = true
            picks = emptySet()
            overBudget = false
        }
    }
    val share: () -> Unit = {
        val source = lines.orEmpty()
        val chosen = picks.sorted()
        val synced = source.any { it.timeMs > 0L }
        val picked = buildList {
            chosen.forEachIndexed { position, index ->

                if (position > 0 && index > chosen[position - 1] + 1) {
                    add(LyricsShareLine(text = "", subText = null, isGap = true))
                }
                val line = source.getOrNull(index) ?: return@forEachIndexed
                val sub = subLines?.getOrNull(index)?.text
                val window = if (synced) singWindow(source, index, chosen.getOrNull(position + 1)) else null
                add(
                    LyricsShareLine(
                        text = line.text,
                        subText = sub?.takeIf { it.isNotBlank() && it != line.text },
                        startMs = window?.first,
                        endMs = window?.second,
                        timing = line.takeIf { synced },
                    ),
                )
            }
        }.filter { it.isGap || it.text.isNotBlank() }

        if (picked.isNotEmpty()) {
            onCard(LyricsShareRequest(song = song, artworkUrl = artworkUrl, lines = picked))
        }
        cancel()
    }

    return LyricsPicker(
        picking = picking,
        picks = picks,
        overBudget = overBudget,
        pick = pick,
        toggle = toggle,
        cancel = cancel,
        share = share,
        beginPicking = beginPicking,
    )
}

@Composable
internal fun LyricsPickBar(

    shareEnabled: Boolean,
    onCancel: () -> Unit,
    onShare: () -> Unit,

    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .fillMaxWidth()
            .playerBarSurface(RoundedCornerShape(18.dp), hazeState)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PickAction(
            label = stringResource(Res.string.cancel),
            icon = Icons.Rounded.Close,
            accent = false,
            enabled = true,
            modifier = Modifier.weight(1f),
            onClick = {
                haptics.play(Haptic.Tap)
                onCancel()
            },
        )
        PickAction(
            label = stringResource(Res.string.share),
            icon = Icons.Rounded.IosShare,
            accent = true,
            enabled = shareEnabled,
            modifier = Modifier.weight(1f),
            onClick = {
                haptics.play(Haptic.Select)
                onShare()
            },
        )
    }
}

@Composable
private fun RowScope.PickAction(
    label: String,
    icon: ImageVector,

    accent: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = if (accent) {
        Color.White.copy(alpha = if (enabled) 1f else 0.3f)
    } else {
        Color.White.copy(alpha = if (enabled) 0.10f else 0.05f)
    }

    val foreground = if (accent) {
        Color(0xFF121212).copy(alpha = if (enabled) 1f else 0.4f)
    } else {
        Color.White.copy(alpha = if (enabled) 0.85f else 0.4f)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.W700,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun singWindow(lines: List<LyricLine>, index: Int, nextPicked: Int?): Pair<Long, Long>? {
    val line = lines.getOrNull(index) ?: return null
    val start = line.timeMs.coerceAtLeast(0L)
    val nextStamp = lines.getOrNull(index + 1)?.timeMs?.takeIf { it > start }
    val end = if (nextPicked == index + 1 && nextStamp != null) {
        nextStamp
    } else {
        val tail = line.sungUntilMs?.takeIf { it > start }?.plus(SHARE_TAIL_MS)
            ?: nextStamp
            ?: (start + SHARE_LINE_FALLBACK_MS)
        minOf(tail, nextStamp ?: Long.MAX_VALUE, start + SHARE_LINE_MAX_MS)
    }
    return start to end
}

private const val SHARE_TAIL_MS = 400L

private const val SHARE_LINE_FALLBACK_MS = 5_000L

private const val SHARE_LINE_MAX_MS = 9_000L
