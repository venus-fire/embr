package dev.venus.embr.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import dev.venus.embr.data.AudioPlayer

/**
 * Pulling down at the top of a feed brings the navigation bar back before the
 * refresh indicator takes over, so the two movements are one gesture instead of
 * two competing ones.
 */
@Composable
fun Modifier.revealNavBarOnPull(): Modifier {
    val hideBar = LocalHideNavBar.current
    return this.nestedScroll(object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y > 0f) hideBar(false)
            return Offset.Zero
        }
    })
}

/** Asks the shell to hide the navigation bar while the user scrolls down. */
val LocalHideNavBar = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Watches a feed's own list state for two things the shell needs: which posts
 * are on screen, so audio that has been scrolled away can show its mini card,
 * and whether the finger is scrolling down, so the bar can get out of the way.
 */
@Composable
fun TrackTopLevelScroll(listState: LazyListState) {
    val hideBar = LocalHideNavBar.current

    LaunchedEffect(listState) {
        var lastIndex = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                if (FeedScroll.navigating) {
                    lastIndex = index
                    lastOffset = offset
                    return@collect
                }
                val delta = when {
                    index != lastIndex -> (index - lastIndex) * 4
                    else -> offset - lastOffset
                }
                if (index == 0 && offset == 0) {
                    hideBar(false)
                } else if (delta > 12) {
                    hideBar(true)
                } else if (delta < -12) {
                    hideBar(false)
                }
                lastIndex = index
                lastOffset = offset
            }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet()
        }.collect { ids ->
            AudioPlayer.visiblePostIds = ids
        }
    }
}


/**
 * Remembers where a feed is scrolled to and puts the reader back there.
 *
 * The row in the middle of the screen is the one worth remembering: a reader
 * scrolling a feed is looking at the middle, and restoring the top row leaves
 * them half a post off. The row is stored by post id, because rows change height
 * as pictures arrive and a pixel offset goes stale.
 */
@androidx.compose.runtime.Composable
fun RememberPosition(
    key: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    itemCount: Int,
    /** Rows in front of the posts: a header, an update card. */
    headerCount: Int = 0,
    itemKeyAt: ((Int) -> String?)? = null,
) {
    val saved = androidx.compose.runtime.remember(key, listState) {
        dev.venus.embr.data.AppCache.positions[key]
    }
    val savedKey = androidx.compose.runtime.remember(key, listState) {
        dev.venus.embr.data.AppCache.topKeys[key]
    }
    val restored = androidx.compose.runtime.remember(key, listState) {
        androidx.compose.runtime.mutableStateOf(false)
    }

    androidx.compose.runtime.DisposableEffect(key) {
        dev.venus.embr.data.AppCache.resolvers[key] = { wanted ->
            (0 until itemCount).firstOrNull { itemKeyAt?.invoke(it) == wanted }
                ?.plus(headerCount)
        }
        onDispose { dev.venus.embr.data.AppCache.resolvers.remove(key) }
    }

    androidx.compose.runtime.LaunchedEffect(key, itemCount) {
        if (!restored.value && itemCount > 0) {
            // itemKeyAt counts posts; the list counts every row, header included.
            val byKey = savedKey?.let { wanted ->
                (0 until itemCount).firstOrNull { itemKeyAt?.invoke(it) == wanted }
                    ?.plus(headerCount)
            }
            val index = byKey ?: saved?.first?.takeIf { it > 0 && it < itemCount }
            if (index != null) {
                centerOn(listState, index, animate = false)
                android.util.Log.i("Embr", "restored $key to row $index of $itemCount")
                holdAnchor(listState, index)
            }
            restored.value = true
        }
    }

    androidx.compose.runtime.LaunchedEffect(key, listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect {
            if (restored.value) {
                val middle = middleItem(listState) ?: return@collect
                val position = middle.index to middle.offset
                if (dev.venus.embr.data.AppCache.positions[key] != position) {
                    dev.venus.embr.data.AppCache.positions[key] = position
                }
                // The row's own key is the post id, so a header row cannot shift
                // the identity the way an index offset did.
                val id = (middle.key as? String) ?: itemKeyAt?.invoke(middle.index - headerCount)
                if (id != null && dev.venus.embr.data.AppCache.topKeys[key] != id) {
                    dev.venus.embr.data.AppCache.topKeys[key] = id
                }
            }
        }
    }
}

/**
 * Fades the feed while it jumps. Scrolling hundreds of rows is slow whatever the
 * animation curve, so the move is a crossfade instead: out, jump, back in.
 */
object FeedScroll {
    /** Set while the app moves the list itself, so it is not read as a drag. */
    var navigating = false
}

object FeedFade {
    val state = androidx.compose.runtime.mutableStateOf(1f)
    var alpha: Float
        get() = state.value
        set(value) { state.value = value }
}

/**
 * Jumps to a row without the scroll cost: fade the feed out, move, fade in.
 */
internal suspend fun crossFadeTo(
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
) {
    // The fade has to drive the feed's alpha frame by frame. Animating a value
    // that nothing draws and then snapping the alpha is a jumpcut, which is what
    // the first version did.
    androidx.compose.animation.core.animate(
        1f,
        0f,
        animationSpec = androidx.compose.animation.core.tween(170),
    ) { value, _ -> FeedFade.alpha = value }
    FeedFade.alpha = 0f
    val target = index.coerceAtLeast(0)
    listState.scrollToItem(target)
    // The layout is not updated by scrollToItem until the list lays out again, so
    // measuring straight after it reads the previous rows and moves the list by a
    // random amount. Give it a couple of frames.
    kotlinx.coroutines.delay(48)
    if (target > 0) {
        // Centre the row while the feed is invisible, so it arrives where the
        // reader left it rather than pinned to the top edge.
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == target }
        if (row != null) {
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            val delta = (row.offset + row.size / 2) - center
            if (delta != 0) listState.scrollBy(delta.toFloat())
        }
    }
    kotlinx.coroutines.delay(16)
    androidx.compose.animation.core.animate(
        0f,
        1f,
        animationSpec = androidx.compose.animation.core.tween(220),
    ) { value, _ -> FeedFade.alpha = value }
    FeedFade.alpha = 1f
}

/**
 * Keeps the restored row where it was put while the pictures above it finish
 * loading. A post with a dozen images grows in stages, and each growth pushes the
 * row off centre.
 *
 * It only moves the list when two measurements agree, and then waits before
 * measuring again. Correcting on the first number it sees made the feed bounce,
 * because a scroll lands a frame or two before the layout reflects it.
 */
internal suspend fun holdAnchor(
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
    maxMs: Long = 6_000,
) {
    val started = android.os.SystemClock.elapsedRealtime()
    var previousDelta = 0
    var corrections = 0
    while (android.os.SystemClock.elapsedRealtime() - started < maxMs && corrections < 5) {
        kotlinx.coroutines.delay(350)
        if (listState.isScrollInProgress) return
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
        val delta = (row.offset + row.size / 2) - center
        // Below this the eye cannot see it, and chasing pixels is what made it
        // jitter.
        if (kotlin.math.abs(delta) < 16) {
            previousDelta = delta
            continue
        }
        val agreed = kotlin.math.abs(delta - previousDelta) < 6
        previousDelta = delta
        if (!agreed) continue
        listState.scrollBy(delta.toFloat())
        corrections++
        kotlinx.coroutines.delay(400)
    }
}

/** The row nearest the middle of the viewport. */
internal fun middleItem(
    listState: androidx.compose.foundation.lazy.LazyListState,
): androidx.compose.foundation.lazy.LazyListItemInfo? {
    val info = listState.layoutInfo
    if (info.visibleItemsInfo.isEmpty()) return null
    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { item ->
        kotlin.math.abs((item.offset + item.size / 2) - center)
    }
}

/**
 * Puts the row in the middle of the screen. A long jump is instant, because
 * animating across hundreds of rows takes a long time and looks broken; a short
 * one eases so the reader can see where they landed.
 */
internal suspend fun centerOn(
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
    animate: Boolean = true,
) {
    if (index <= 0) {
        if (animate) listState.animateScrollToItem(0) else listState.scrollToItem(0)
        return
    }
    val distance = kotlin.math.abs(index - listState.firstVisibleItemIndex)
    if (animate && distance <= 40) {
        listState.animateScrollToItem(index)
    } else {
        listState.scrollToItem(index)
    }
    // The row is now at the top; shift so it sits in the middle. Its height is
    // only known once it has been laid out, which the scroll above guaranteed.
    suspend fun reelIn() {
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
        val delta = (row.offset + row.size / 2) - center
        if (delta != 0 && !listState.isScrollInProgress) listState.scrollBy(delta.toFloat())
    }
    reelIn()
    if (!animate) {
        // Pictures above the restored row finish loading shortly after, which
        // changes its height and pushes it off centre. Reel it back twice while
        // the reader is still settling.
        kotlinx.coroutines.delay(400)
        reelIn()
        kotlinx.coroutines.delay(700)
        reelIn()
    }
}
