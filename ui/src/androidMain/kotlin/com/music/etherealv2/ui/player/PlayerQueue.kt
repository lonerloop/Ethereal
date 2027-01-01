package com.music.etherealv2.ui.player

import com.music.etherealv2.ui.components.trackArtSize
import androidx.compose.ui.layout.ContentScale
import com.music.etherealv2.sharedui.resources.*
import com.music.etherealv2.ui.components.ExplicitSongTitle

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd

import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.music.etherealv2.ui.components.longPressMenuClickable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import coil3.compose.AsyncImage
import com.music.etherealv2.ui.components.thumbnailBorder
import com.music.etherealv2.ui.icons.EtherealIcons
import com.music.etherealv2.data.model.QueueEntryIdentity
import com.music.etherealv2.data.model.QueueTier
import com.music.etherealv2.data.model.Song
import com.music.etherealv2.playback.autoplaySectionStart
import com.music.etherealv2.ui.AppUi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun keepScrollInList(listState: LazyListState) = object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = available

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (available.y > 0f && !listState.canScrollBackward) available else Velocity.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

private val QUEUE_ROW_MOTION = tween<IntOffset>(durationMillis = 200, easing = FastOutSlowInEasing)

internal fun Modifier.fadingEdges(bottomInset: Dp = 0.dp): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        val bottom = (size.height - bottomInset.toPx()).coerceAtLeast(0f)
        clipRect(bottom = bottom) {
            this@drawWithContent.drawContent()
            val fade = 28.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startY = 0f,
                    endY = fade,
                ),
                blendMode = BlendMode.DstIn,
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startY = bottom - fade,
                    endY = bottom,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

internal data class QueueTrack(
    val timelineIndex: Int,
    val song: Song,
    val key: String,
    val uniqueEntryId: String? = null,
    val uniqueSongReference: Boolean = false,
)

private fun QueueTrack.sameEntryAs(other: QueueTrack): Boolean =
    if (uniqueEntryId != null && other.uniqueEntryId != null) {
        uniqueEntryId == other.uniqueEntryId && song.videoId == other.song.videoId
    } else {
        uniqueSongReference && other.uniqueSongReference && song === other.song
    }

private class QueueTap(val track: QueueTrack, val viewportOffset: Int, val fromHistory: Boolean) {

    fun matches(playing: QueueTrack): Boolean = track.sameEntryAs(playing) ||
        (track.song.videoId == playing.song.videoId && track.song.queueEntryId == playing.song.queueEntryId)
}

internal enum class QueueSection { USER, CONTEXT, AUTOPLAY }

internal class QueueTracks(
    val nowPlaying: QueueTrack?,
    val user: List<QueueTrack>,
    val context: List<QueueTrack>,
    val autoplay: List<QueueTrack>,
    val history: List<QueueTrack> = emptyList(),
) {
    operator fun get(section: QueueSection): List<QueueTrack> = when (section) {
        QueueSection.USER -> user
        QueueSection.CONTEXT -> context
        QueueSection.AUTOPLAY -> autoplay
    }

    companion object {
        val EMPTY = QueueTracks(null, emptyList(), emptyList(), emptyList())
    }
}

internal fun splitQueue(queue: List<Song>, currentIndex: Int, showHistory: Boolean = false): QueueTracks {
    if (currentIndex !in queue.indices) return QueueTracks.EMPTY

    val seen = HashMap<String, Int>()
    val occurrence = IntArray(queue.size) { i ->
        val id = queue[i].videoId
        seen.getOrDefault(id, 0).also { seen[id] = it + 1 }
    }

    val usedKeys = HashSet<String>()
    val entryCounts = queue.mapNotNull { it.queueEntryId }.groupingBy { it }.eachCount()
    val referenceCounts = java.util.IdentityHashMap<Song, Int>()
    queue.forEach { referenceCounts[it] = (referenceCounts[it] ?: 0) + 1 }
    fun track(index: Int, prefix: String): QueueTrack {
        val song = queue[index]
        val base = prefix + "_" + (song.queueEntryId ?: "${song.videoId}#${occurrence[index]}")
        var key = base
        var repeat = 1
        while (!usedKeys.add(key)) key = base + "~" + repeat++
        return QueueTrack(
            index, song, key,
            uniqueEntryId = song.queueEntryId?.takeIf { entryCounts[it] == 1 },
            uniqueSongReference = referenceCounts[song] == 1,
        )
    }
    val user = ArrayList<QueueTrack>()
    val context = ArrayList<QueueTrack>()
    val autoplay = ArrayList<QueueTrack>()
    for (index in currentIndex + 1 until queue.size) {
        when (queue[index].queueTier) {
            QueueTier.USER_QUEUE -> user += track(index, "user")
            QueueTier.CONTEXT -> context += track(index, "context")
            QueueTier.AUTOPLAY -> autoplay += track(index, "autoplay")
        }
    }
    val history = if (showHistory) (0 until currentIndex).map { track(it, "history") } else emptyList()
    return QueueTracks(track(currentIndex, "np"), user, context, autoplay, history)
}

private fun LazyItemScope.queueMotion(reduceAnimation: Boolean, heading: Boolean = false): Modifier =
    if (reduceAnimation) Modifier else Modifier.animateItem(
        fadeInSpec = if (heading) null else tween(160),
        fadeOutSpec = null,
        placementSpec = QUEUE_ROW_MOTION,
    )

private fun LazyListScope.queueHeadingItem(
    key: String,
    visible: Boolean,
    reduceAnimation: Boolean,
    hasPreviousSection: Boolean,
    content: @Composable () -> Unit,
) {
    if (!hasPreviousSection) {
        if (visible) {
            item(key = key) {
                Box(Modifier.bleedHorizontally(PLAYER_GUTTER)) {
                    Box(Modifier.padding(horizontal = PLAYER_GUTTER)) { content() }
                }
            }
        }
        return
    }
    item(key = key) {
        AnimatedVisibility(
            visible = visible,

            modifier = queueMotion(reduceAnimation, heading = true).bleedHorizontally(PLAYER_GUTTER),
            enter = if (reduceAnimation) EnterTransition.None else
                fadeIn(tween(160)) + expandVertically(tween(160), expandFrom = Alignment.Top),
            exit = if (reduceAnimation) ExitTransition.None else
                fadeOut(tween(140)) + shrinkVertically(tween(140), shrinkTowards = Alignment.Top),
            label = key,
        ) {
            Box(Modifier.padding(horizontal = PLAYER_GUTTER)) { content() }
        }
    }
}

private fun upcomingStartIndex(tracks: QueueTracks): Int {
    if (tracks.history.isEmpty()) return 0
    val userHeading = 1 + tracks.history.size
    if (tracks.user.isNotEmpty()) return userHeading
    val contextHeading = userHeading + 1
    if (tracks.context.isNotEmpty()) return contextHeading

    return contextHeading + 1
}

@Composable
internal fun InlineQueue(
    queue: List<Song>,
    currentIndex: Int,
    autoplayEnabled: Boolean,

    controlsLocked: Boolean,
    hazeState: HazeState,
    onJumpTo: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onClear: () -> Unit,
    onSongMenu: (Int, Song) -> Unit = { _, _ -> },

    onSwipeToQueue: (suspend (Int, Song) -> Boolean)? = null,
    undoNotice: @Composable (HazeState) -> Unit = {},
    selection: QueueSelectionState? = null,
    onBulkAction: suspend (List<Song>, QueueBulkAction) -> Boolean = { _, _ -> false },
    onRemoveSelected: suspend (List<QueueEntryIdentity>) -> Unit = {},

    onAddAllToPlaylist: ((List<Song>) -> Unit)? = null,

    gesturesEnabled: Boolean = true,
    onScrollingChange: (Boolean) -> Unit = {},
    onDragActiveChange: (Boolean) -> Unit = {},

    playerDeckInset: Dp = 0.dp,

    collapsePlayerOnScroll: Boolean = false,
    onRevealPlayer: () -> Unit = {},
    onHidePlayer: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var footerHeight by remember { mutableStateOf(0.dp) }
    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect(onScrollingChange)
    }
    val keepScroll = remember(listState) { keepScrollInList(listState) }
    val controlsOnScroll = rememberPlayerControlsOnScroll(
        enabled = collapsePlayerOnScroll,
        onReveal = onRevealPlayer,
        onHide = onHidePlayer,
    )
    val showHistory by PlayerSettings.showQueueHistory.collectAsStateWithLifecycle()
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val swipeToPlayNext by AppUi.host.swipeToPlayNext.collectAsStateWithLifecycle()
    val tracks = remember(queue, currentIndex, showHistory) { splitQueue(queue, currentIndex, showHistory) }

    val selectionState = selection ?: remember { QueueSelectionState() }
    val canAddAll = onAddAllToPlaylist != null
    val allTracks = remember(tracks) { tracks.rows }
    val latestTracks by rememberUpdatedState(tracks)
    val drag = rememberQueueDrag(listState, tracks, onMove, onDragActiveChange)
    LaunchedEffect(tracks, selectionState.active) {
        selectionState.retain(allTracks)
        if (selectionState.active) drag.held?.let { drag.end(it.key) }
    }
    val swipesEnabled = !controlsLocked && !selectionState.active && gesturesEnabled && drag.held == null
    fun addAll(rows: List<QueueTrack>) {
        if (!selectionState.active && rows.isNotEmpty()) onAddAllToPlaylist?.invoke(rows.map { it.song })
    }
    fun resolveSwipeTrack(original: QueueTrack): QueueTrack? {
        val live = tracks.history.firstOrNull { it.key == original.key }
            ?: tracks.user.firstOrNull { it.key == original.key }
            ?: tracks.context.firstOrNull { it.key == original.key }
            ?: tracks.autoplay.firstOrNull { it.key == original.key }

        return live?.takeIf { it.sameEntryAs(original) }
    }
    val canCommitSwipe: (QueueTrack, QueueSwipeAction) -> Boolean = { original, action ->
        val live = resolveSwipeTrack(original)
        val destination = if (swipeToPlayNext) tracks.user.firstOrNull() else tracks.user.lastOrNull()
        swipesEnabled && live != null &&
            (action == QueueSwipeAction.REMOVE || (onSwipeToQueue != null &&
                live.key != destination?.key))
    }
    val commitSwipe: suspend (QueueTrack, QueueSwipeAction) -> Boolean = { original, action ->
        val live = resolveSwipeTrack(original)
        if (live != null && canCommitSwipe(original, action)) {
            when (action) {
                QueueSwipeAction.REMOVE -> {
                    onRemove(live.timelineIndex)
                    true
                }
                QueueSwipeAction.QUEUE -> {
                    val moveToHead = swipeToPlayNext
                    if (onSwipeToQueue?.invoke(live.timelineIndex, live.song) == true) {

                        withTimeoutOrNull(2_000) {
                            snapshotFlow {
                                val rows = latestTracks.user
                                val destination = if (moveToHead) rows.firstOrNull() else rows.lastOrNull()
                                destination != null && destination.sameEntryAs(live)
                            }.first { it }
                        } == true
                    } else false
                }
            }
        } else false
    }
    val nowPlaying = tracks.nowPlaying
    val contextSong = tracks.context.firstOrNull()?.song
    val contextTitle = contextSong?.playbackSource?.takeIf { it.isNotBlank() }
        ?: contextSong?.albumName?.takeIf { it.isNotBlank() }
        ?: nowPlaying?.song?.playbackSource?.takeIf { it.isNotBlank() }
        ?: nowPlaying?.song?.albumName?.takeIf { it.isNotBlank() }

    var hasScrolledOnce by remember { mutableStateOf(false) }

    val pendingTap = remember { arrayOfNulls<QueueTap>(1) }
    val anchoredTapKey = remember { arrayOfNulls<String>(1) }
    val jumpTo: (Int) -> Unit = { index ->
        val row = latestTracks.rows.firstOrNull { it.timelineIndex == index }
        val offset = row?.let { r -> listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == r.key }?.offset }
        pendingTap[0] = if (row != null && offset != null) {
            QueueTap(row, offset, fromHistory = latestTracks.history.any { it.key == row.key })
        } else null
        onJumpTo(index)
    }

    SideEffect {
        val tap = pendingTap[0] ?: return@SideEffect
        val playing = nowPlaying ?: return@SideEffect
        if (!tap.matches(playing)) return@SideEffect
        pendingTap[0] = null
        if (selectionState.active || drag.held != null) return@SideEffect
        anchoredTapKey[0] = playing.key

        if (tap.fromHistory) return@SideEffect

        listState.requestScrollToItem(upcomingStartIndex(tracks), -tap.viewportOffset)
    }
    LaunchedEffect(currentIndex, nowPlaying?.key, showHistory) {
        val target = upcomingStartIndex(latestTracks)
        val scrolledAway = listState.firstVisibleItemIndex != target || listState.firstVisibleItemScrollOffset != 0
        val anchoredByTap = nowPlaying != null && anchoredTapKey[0] == nowPlaying.key
        anchoredTapKey[0] = null

        pendingTap[0]?.let { tap -> if (nowPlaying == null || !tap.matches(nowPlaying)) pendingTap[0] = null }
        if (!selectionState.active && drag.held == null && nowPlaying != null) {
            if (scrolledAway && !anchoredByTap) {
                if (hasScrolledOnce) {
                    listState.animateScrollToItem(target)
                } else {
                    listState.scrollToItem(target)
                }
            }
            hasScrolledOnce = true
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (selectionState.active) {
                    stringResource(Res.string.queue_selected_count, selectionState.selected(allTracks).size)
                } else stringResource(Res.string.queue),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            if (selectionState.active) {
                TextButton(
                    onClick = { selectionState.selectAll(allTracks) },
                    enabled = !selectionState.busy && allTracks.isNotEmpty(),
                ) {
                    Text(stringResource(Res.string.queue_select_all), color = Color.White)
                }
                IconButton(onClick = selectionState::clear) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(Res.string.queue_close_selection), tint = Color.White)
                }
            } else if (selection != null) {
                Text(
                    text = stringResource(Res.string.queue_select),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = if (controlsLocked) 0.25f else 0.75f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable(enabled = !controlsLocked, onClick = selectionState::start)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .bleedHorizontally(PLAYER_GUTTER),
        ) {
            LazyColumn(
                state = listState,

                overscrollEffect = null,
                modifier = (if (collapsePlayerOnScroll) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                    .fadingEdges(bottomInset = playerDeckInset)
                    .then(
                        if (!reduceDynamicBlur) {

                            Modifier.hazeSource(hazeState, zIndex = 1f)
                        } else Modifier,
                    )

                    .nestedScroll(keepScroll)
                    .then(if (collapsePlayerOnScroll) Modifier.nestedScroll(controlsOnScroll) else Modifier),
                contentPadding = PaddingValues(start = PLAYER_GUTTER, end = PLAYER_GUTTER, bottom = footerHeight + playerDeckInset),
            ) {
                queueHeadingItem(
                    "header-history", tracks.history.isNotEmpty(), reduceAnimation,
                    hasPreviousSection = false,
                ) {
                    QueueHeading(
                        title = stringResource(Res.string.previously_played),
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                    ) {
                        if (!selectionState.active) if (canAddAll) QueueAddAllButton(controlsLocked) { addAll(tracks.history) }
                    }
                }
                if (tracks.history.isNotEmpty()) {
                    items(tracks.history, key = { it.key }) { track ->
                        SwipeableQueueRow(
                            track = track,
                            onClick = { jumpTo(track.timelineIndex) },
                            onLongPress = { onSongMenu(track.timelineIndex, track.song) },
                            locked = controlsLocked,
                            selection = selectionState,
                            swipesEnabled = swipesEnabled,
                            reduceAnimation = reduceAnimation,
                            canCommitSwipe = canCommitSwipe,
                            commitSwipe = commitSwipe,
                            modifier = queueMotion(reduceAnimation),
                        )
                    }
                }
                queueHeadingItem(
                    "header-user-queue", tracks.user.isNotEmpty(), reduceAnimation,
                    hasPreviousSection = tracks.history.isNotEmpty(),
                ) {
                    QueueHeading(
                        title = stringResource(Res.string.next_in_queue),
                        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
                        hasClearAction = true,
                    ) {
                        if (!selectionState.active) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (canAddAll) {
                                    QueueAddAllButton(controlsLocked) { addAll(tracks.user) }
                                    Spacer(Modifier.width(4.dp))
                                }
                                QueueClearButton(MaterialTheme.typography.labelLarge, controlsLocked, onClear)
                            }
                        }
                    }
                }
                if (tracks.user.isNotEmpty()) {
                    queueSection(tracks.user, QueueSection.USER, drag, controlsLocked, jumpTo, onSongMenu,
                        swipesEnabled, reduceAnimation, canCommitSwipe, commitSwipe, selectionState)
                }
                queueHeadingItem(
                    "header-context", tracks.context.isNotEmpty(), reduceAnimation,
                    hasPreviousSection = tracks.history.isNotEmpty() || tracks.user.isNotEmpty(),
                ) {
                    QueueHeading(
                        title = if (contextTitle != null) {
                            stringResource(Res.string.next_from, contextTitle)
                        } else {
                            stringResource(Res.string.queue)
                        },
                        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
                    ) {
                        if (!selectionState.active) if (canAddAll) QueueAddAllButton(controlsLocked) { addAll(tracks.context) }
                    }
                }
                if (tracks.context.isNotEmpty()) {
                    queueSection(tracks.context, QueueSection.CONTEXT, drag, controlsLocked, jumpTo, onSongMenu,
                        swipesEnabled, reduceAnimation, canCommitSwipe, commitSwipe, selectionState)
                }
                queueHeadingItem(
                    "autoplay-heading", autoplayEnabled || tracks.autoplay.isNotEmpty(), reduceAnimation,
                    hasPreviousSection = tracks.history.isNotEmpty() || tracks.user.isNotEmpty() || tracks.context.isNotEmpty(),
                ) {
                    AutoplayHeading(hasTracks = tracks.autoplay.isNotEmpty()) {
                        if (canAddAll && !selectionState.active && tracks.autoplay.isNotEmpty()) {
                            QueueAddAllButton(controlsLocked) { addAll(tracks.autoplay) }
                        }
                    }
                }
                if (autoplayEnabled || tracks.autoplay.isNotEmpty()) {
                    queueSection(tracks.autoplay, QueueSection.AUTOPLAY, drag, controlsLocked, jumpTo, onSongMenu,
                        swipesEnabled, reduceAnimation, canCommitSwipe, commitSwipe, selectionState)
                }
            }

            drag.held?.let { held ->
                Box(Modifier.matchParentSize().padding(horizontal = PLAYER_GUTTER)) {
                    InlineQueueRow(
                        song = held.song,
                        onClick = {},
                        draggable = true,
                        lifted = true,
                        modifier = Modifier.offset { IntOffset(0, drag.heldTop.roundToInt()) },
                    )
                }
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = PLAYER_GUTTER)
                    .padding(bottom = playerDeckInset)
                    .onSizeChanged { footerHeight = with(density) { it.height.toDp() } },
            ) {
                undoNotice(hazeState)
                QueueSelectionBar(
                    selectionState,
                    allTracks,
                    queue,
                    reduceAnimation,
                    onBulkAction,
                    onRemoveSelected,
                    hazeState,
                )
            }
        }
    }
}

private fun LazyListScope.queueSection(
    rows: List<QueueTrack>,
    section: QueueSection,
    drag: QueueDrag,
    locked: Boolean,
    onJumpTo: (Int) -> Unit,
    onSongMenu: (Int, Song) -> Unit,
    swipesEnabled: Boolean,
    reduceAnimation: Boolean,
    canCommitSwipe: (QueueTrack, QueueSwipeAction) -> Boolean,
    commitSwipe: suspend (QueueTrack, QueueSwipeAction) -> Boolean,
    selection: QueueSelectionState,
) {
    items(rows, key = { it.key }) { track ->
        val held = drag.held?.key == track.key
        if (held) {

            DisposableEffect(Unit) { onDispose { drag.end(track.key) } }
        }
        SwipeableQueueRow(
            track = track,
            onClick = { onJumpTo(track.timelineIndex) },
            onLongPress = { onSongMenu(track.timelineIndex, track.song) },
            locked = locked,
            selection = selection,
            draggable = !locked,
            onDragStart = { drag.start(track.key, section) },
            onDrag = drag::drag,
            onDragEnd = { drag.end(track.key) },
            swipesEnabled = swipesEnabled && !held,
            reduceAnimation = reduceAnimation,
            canCommitSwipe = canCommitSwipe,
            commitSwipe = commitSwipe,
            modifier = if (held) Modifier.alpha(0f) else queueMotion(reduceAnimation),
        )
    }
}

@Composable
private fun SwipeableQueueRow(
    track: QueueTrack,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    locked: Boolean,
    swipesEnabled: Boolean,
    reduceAnimation: Boolean,
    canCommitSwipe: (QueueTrack, QueueSwipeAction) -> Boolean,
    commitSwipe: suspend (QueueTrack, QueueSwipeAction) -> Boolean,
    modifier: Modifier = Modifier,
    selection: QueueSelectionState? = null,
    draggable: Boolean = false,
    onDragStart: () -> Unit = {},
    onDrag: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
) {
    if (selection?.active == true) {
        InlineQueueRow(
            song = track.song,
            onClick = { selection.toggle(track) },
            locked = locked || selection.busy,
            selectionChecked = selection.isSelected(track),
            modifier = modifier,
        )
        return
    }
    QueueSwipeRow(
        track = track,
        enabled = swipesEnabled,
        reduceAnimation = reduceAnimation,
        canCommit = canCommitSwipe,
        onCommit = commitSwipe,
        modifier = modifier,
    ) { interactive ->

        val currentInteractive by rememberUpdatedState(interactive)
        val currentDragStart by rememberUpdatedState(onDragStart)
        val currentDrag by rememberUpdatedState(onDrag)
        val currentDragEnd by rememberUpdatedState(onDragEnd)
        var handleDragging by remember(track.key) { mutableStateOf(false) }
        InlineQueueRow(
            song = track.song,
            onClick = { if (interactive) onClick() },
            onLongPress = { if (interactive) onLongPress() },
            locked = locked,
            controlsVisible = interactive,
            draggable = draggable,
            onDragStart = {
                handleDragging = currentInteractive
                if (handleDragging) currentDragStart()
            },
            onDrag = { if (handleDragging) currentDrag(it) },
            onDragEnd = {
                if (handleDragging) currentDragEnd()
                handleDragging = false
            },
        )
    }
}

@Composable
private fun QueueHeading(
    title: String,
    modifier: Modifier = Modifier,
    hasClearAction: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.weight(1f),
        )
        QueueHeadingActions(hasClearAction = hasClearAction, content = trailing)
    }
}

@Composable
private fun QueueHeadingActions(
    hasClearAction: Boolean = false,
    content: @Composable () -> Unit,
) {

    val handleOffset = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 4.dp else (-4).dp
    val handleEndInset = 4.dp - handleOffset + 20.dp * (4f / 24f)
    val actionEndInset = if (hasClearAction) {
        8.dp
    } else {

        val minimumSize = LocalMinimumInteractiveComponentSize.current
        val buttonSize = if (minimumSize.value > 40f) minimumSize else 40.dp
        (buttonSize - 20.dp) / 2 + 20.dp * (3f / 24f)
    }
    Box(Modifier.offset(x = actionEndInset - handleEndInset)) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueAddAllButton(locked: Boolean, onClick: () -> Unit) {
    val label = stringResource(Res.string.queue_add_all_to_playlist)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(containerColor = Color(0xFF282828), contentColor = Color.White) {
                Text(label, color = Color.White)
            }
        },
        state = rememberTooltipState(),
        focusable = false,
        enableUserInput = !locked,
    ) {
        IconButton(onClick = onClick, enabled = !locked) {
            Icon(
                Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = label,
                tint = Color.White.copy(alpha = if (locked) 0.25f else 0.75f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun QueueClearButton(style: TextStyle, locked: Boolean, onClear: () -> Unit) {
    Text(
        text = stringResource(Res.string.clear),
        style = style,
        color = Color.White.copy(alpha = if (locked) 0.25f else 0.75f),
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .clickable(enabled = !locked, onClick = onClear)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun AutoplayHeading(
    hasTracks: Boolean,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            EtherealIcons.Infinity,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.autoplay),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Text(
                text = stringResource(
                    if (hasTracks) Res.string.autoplay_queue_description else Res.string.autoplay_empty_description,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
        QueueHeadingActions(content = trailing)
    }
}

private val QUEUE_EDGE_SCROLL_ZONE = 40.dp
private val QUEUE_EDGE_SCROLL_SPEED = 340.dp

fun edgeScrollSpeed(
    top: Float,
    bottom: Float,
    viewportStart: Int,
    viewportEnd: Int,
    zone: Float,
    speed: Float,
): Float {
    if (zone <= 0f) return 0f
    val intoStart = (viewportStart + zone) - top
    val intoEnd = bottom - (viewportEnd - zone)
    val reach = when {
        intoStart > 0f && intoEnd <= 0f -> -intoStart
        intoEnd > 0f && intoStart <= 0f -> intoEnd
        else -> return 0f
    }
    val ramp = speed * (0.2f + 0.8f * (abs(reach) / zone).coerceAtMost(1f))
    return if (reach < 0f) -ramp else ramp
}

@Composable
private fun rememberQueueDrag(
    listState: LazyListState,
    tracks: QueueTracks,
    onMove: (Int, Int) -> Unit,
    onActiveChange: (Boolean) -> Unit,
): QueueDrag {
    val drag = remember(listState) { QueueDrag(listState) }
    drag.tracks = tracks
    drag.onMove = onMove
    drag.onActiveChange = onActiveChange
    with(LocalDensity.current) {
        drag.edgeZone = QUEUE_EDGE_SCROLL_ZONE.toPx()
        drag.edgeSpeed = QUEUE_EDGE_SCROLL_SPEED.toPx()
    }

    val direction = drag.autoScrollDir
    LaunchedEffect(drag, direction) {
        if (direction == 0) return@LaunchedEffect
        listState.scroll {
            var previous = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }

                val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(1f / 30f)
                previous = now

                if (scrollBy(drag.autoScrollSpeed * seconds) == 0f) break
                drag.scrolled()
            }
        }
    }
    return drag
}

private class QueueDrag(private val listState: LazyListState) {
    var tracks = QueueTracks.EMPTY
    var onMove: (Int, Int) -> Unit = { _, _ -> }

    var onActiveChange: (Boolean) -> Unit = {}

    var edgeZone = 0f
    var edgeSpeed = 0f

    var held by mutableStateOf<QueueTrack?>(null)
        private set

    var heldTop by mutableFloatStateOf(0f)
        private set

    var autoScrollDir by mutableIntStateOf(0)
        private set

    var autoScrollSpeed = 0f
        private set

    private var section = QueueSection.USER
    private var heldCenter = 0f
    private var heldSize = 0

    private var awaiting: Int? = null

    fun start(key: String, section: QueueSection) {
        val track = tracks[section].firstOrNull { it.key == key } ?: return
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        this.section = section
        heldSize = item.size
        heldCenter = item.offset + item.size / 2f
        heldTop = item.offset.toFloat()
        awaiting = null
        held = track
        onActiveChange(true)
    }

    fun drag(deltaY: Float) = settle(deltaY)

    fun scrolled() = settle(0f)

    fun end(key: String) {
        if (held?.key != key) return
        held = null
        awaiting = null
        setAutoScroll(0f)
        onActiveChange(false)
    }

    private fun settle(deltaY: Float) {
        val key = held?.key ?: return
        val rows = tracks[section]
        val info = listState.layoutInfo
        val items = info.visibleItemsInfo
        val half = heldSize / 2f

        var center = heldCenter + deltaY
        rows.firstOrNull()?.let { first ->
            items.firstOrNull { it.key == first.key }?.let { center = center.coerceAtLeast(it.offset + half) }
        }
        rows.lastOrNull()?.let { last ->
            items.firstOrNull { it.key == last.key }?.let { center = center.coerceAtMost(it.offset + it.size - half) }
        }
        heldCenter = center
        val top = center - half
        val minTop = info.viewportStartOffset.toFloat()
        val viewportEnd = info.viewportEndOffset - info.afterContentPadding
        heldTop = top.coerceIn(minTop, (viewportEnd - heldSize).toFloat().coerceAtLeast(minTop))

        val dragged = items.firstOrNull { it.key == key } ?: return setAutoScroll(0f)
        aimAutoScroll(top, key, rows)

        awaiting?.let {
            if (dragged.index != it) return
            awaiting = null
        }
        val target = items
            .filter { item -> item.key != key && rows.any { it.key == item.key } }
            .minByOrNull { abs(it.offset + it.size / 2f - center) }
            ?: return

        if (abs(center - (target.offset + target.size / 2f)) > target.size / 2f) return

        if (target.index == listState.firstVisibleItemIndex && listState.canScrollBackward) return
        val from = rows.firstOrNull { it.key == key }?.timelineIndex ?: return
        val to = rows.firstOrNull { it.key == target.key }?.timelineIndex ?: return
        onMove(from, to)
        awaiting = target.index
    }

    private fun aimAutoScroll(top: Float, key: String, rows: List<QueueTrack>) {
        val info = listState.layoutInfo
        val speed = edgeScrollSpeed(
            top = top,
            bottom = top + heldSize,
            viewportStart = info.viewportStartOffset,
            viewportEnd = info.viewportEndOffset - info.afterContentPadding,
            zone = edgeZone,
            speed = edgeSpeed,
        )
        val blocked = when {
            speed < 0f -> rows.firstOrNull()?.key == key || !listState.canScrollBackward
            speed > 0f -> rows.lastOrNull()?.key == key || !listState.canScrollForward
            else -> true
        }
        setAutoScroll(if (blocked) 0f else speed)
    }

    private fun setAutoScroll(speed: Float) {
        autoScrollSpeed = speed
        val direction = when {
            speed > 0f -> 1
            speed < 0f -> -1
            else -> 0
        }
        if (autoScrollDir != direction) autoScrollDir = direction
    }
}

@Composable
fun QueueSongPreview(song: Song) {
    InlineQueueRow(song = song, onClick = {}, preview = true)
}

@Composable
private fun InlineQueueRow(
    song: Song,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    selectionChecked: Boolean? = null,
    preview: Boolean = false,
    modifier: Modifier = Modifier,

    locked: Boolean = false,

    controlsVisible: Boolean = true,

    draggable: Boolean = false,

    lifted: Boolean = false,
    onDragStart: () -> Unit = {},
    onDrag: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
) {
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr

    val handle: @Composable () -> Unit = {
        if (draggable) {
            Icon(
                Icons.Rounded.DragHandle,
                contentDescription = stringResource(Res.string.drag_to_reorder),
                tint = Color.White.copy(alpha = 0.4f),
                modifier = Modifier
                    .size(20.dp)
                    .alpha(if (controlsVisible) 1f else 0f)
                    .then(if (controlsVisible) Modifier else Modifier.clearAndSetSemantics {})
                    .offset(x = if (ltr) 4.dp else (-4).dp)
                    .pointerInput(controlsVisible) {
                        if (!controlsVisible) return@pointerInput
                        detectDragGestures(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() },
                            onDrag = { change, amount ->
                                change.consume()
                                onDrag(amount.y)
                            },
                        )
                    },
            )
            Spacer(Modifier.width(4.dp))
        } else if (ltr) {
            Spacer(Modifier.width(24.dp))
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (lifted || selectionChecked == true) Color.White.copy(alpha = 0.06f) else Color.Transparent)

            .then(
                if (selectionChecked != null) Modifier.clickable(enabled = !locked, onClick = onClick)
                else Modifier.longPressMenuClickable(enabled = !locked, onClick = onClick, onLongClick = onLongPress),
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionChecked != null) {
            Checkbox(
                checked = selectionChecked,
                onCheckedChange = { onClick() },
                enabled = !locked,
                modifier = Modifier.size(32.dp),
            )
        } else if (!preview && !ltr) {
            handle()
        }
        AsyncImage(
            model = rememberRemoteArtworkUrl(song),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .trackArtSize(44.dp, song.isVideo)
                .clip(RoundedCornerShape(6.dp))
                .thumbnailBorder(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.08f)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(
                song = song,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.92f),
            )
            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            selectionChecked != null -> Spacer(Modifier.width(24.dp))
            !preview -> handle()
        }
    }
}
