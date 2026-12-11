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
                } else if (delta < -48) {
                    // A longer upward flick is needed before the bar comes back,
                    // so a small correction on the way up does not bring it in.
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
 * Remembers how far the feed is scrolled and puts the reader back there.
 *
 * The distance is the first visible row plus the pixels scrolled into it, which
 * is what the list itself uses to describe a position. The row is also stored by
 * post id, so a refresh that inserts posts above it can still find the same post
 * and restore the pixel offset inside it. Nothing here animates or corrects after
 * the fact, which is what made the feed bounce.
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
    val settled = androidx.compose.runtime.remember(key, listState) {
        androidx.compose.runtime.mutableStateOf(false)
    }

    androidx.compose.runtime.DisposableEffect(key) {
        dev.venus.embr.data.AppCache.resolvers[key] = { wanted ->
            (0 until itemCount).firstOrNull { itemKeyAt?.invoke(it) == wanted }
                ?.plus(headerCount)
        }
        onDispose { dev.venus.embr.data.AppCache.resolvers.remove(key) }
    }

    // Restoring is retried while the feed is still filling in. The saved post may
    // not be among the rows yet, either because the cache was written a moment
    // before the last page arrived or because a page is still on its way, and
    // landing on the right post later beats landing on a row number now.
    androidx.compose.runtime.LaunchedEffect(key, itemCount) {
        // Once the restore has landed it never moves the list again. It used to
        // re-run when a refresh changed the item count, which is what made a pull
        // occasionally jump the feed somewhere else.
        if (settled.value || itemCount <= 0) return@LaunchedEffect
        val byKey = savedKey?.let { wanted ->
            (0 until itemCount).firstOrNull { itemKeyAt?.invoke(it) == wanted }
                ?.plus(headerCount)
        }
        if (byKey != null) {
            // Row first, pixels second. A row above that has not been measured yet
            // (a photo still decoding, a long reblog still laying out) clamps the
            // offset when both are asked for at once, which is why only some posts
            // left the position a little off. Applying the offset after the list
            // has measured the rows lands it exactly.
            listState.scrollToItem(byKey)
            val wanted = saved?.second ?: 0
            if (wanted != 0) {
                // Applied once the rows have been measured, so the offset is not
                // clamped away by a row that has not reported its height yet.
                kotlinx.coroutines.delay(60)
                listState.scrollToItem(byKey, wanted)
            }
            settled.value = true
            android.util.Log.i("Embr", "restored $key to row $byKey by post id")
        } else if (saved != null && saved.first > 0) {
            // A provisional landing from the row number, corrected above as soon
            // as the post turns up.
            listState.scrollToItem(saved.first, saved.second)
            android.util.Log.i("Embr", "restored $key to row ${saved.first} while waiting")
        } else {
            settled.value = true
        }
    }

    androidx.compose.runtime.LaunchedEffect(key, listState) {
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            // The anchor is the first row whose top is inside the viewport, not
            // the row that is cut off at the top. A cut row changes height when a
            // picture inside it finishes decoding, and the pixel offset into it
            // then means somewhere else; a whole row that starts below the top
            // edge does not move.
            val anchor = info.visibleItemsInfo.firstOrNull {
                it.offset >= info.viewportStartOffset
            } ?: info.visibleItemsInfo.firstOrNull()
            val index = anchor?.index ?: 0
            // Negative offset means "place this row this many pixels below the top
            // edge", which is the convention scrollToItem uses.
            val offset = -(anchor?.offset?.minus(info.viewportStartOffset) ?: 0)
            Triple(index, offset, anchor?.key as? String)
        }.collect { (index, offset, id) ->
            // Recording waits until the restore has found its row, so a provisional
            // landing cannot overwrite the saved post.
            if (settled.value || savedKey == null) {
                val position = index to offset
                if (dev.venus.embr.data.AppCache.positions[key] != position) {
                    dev.venus.embr.data.AppCache.positions[key] = position
                }
                // At the very top the anchor is the header row, which has no post
                // id. The old id has to be cleared there, or the next launch finds
                // it again and jumps back down past the top the reader chose.
                if (index == 0) {
                    if (dev.venus.embr.data.AppCache.topKeys[key] != "") {
                        dev.venus.embr.data.AppCache.topKeys[key] = ""
                    }
                } else if (id != null && dev.venus.embr.data.AppCache.topKeys[key] != id) {
                    dev.venus.embr.data.AppCache.topKeys[key] = id
                }
            }
        }
    }
}

/**
 * Fades the feed while it jumps. Scrolling hundreds of rows is slow whatever the
 * animation curve, so the move is a crossfade instead: out, move, back in.
 */
/** True when the row at the top of the list is the post that was saved. */
private fun byKeyFound(
    listState: androidx.compose.foundation.lazy.LazyListState,
    savedKey: String?,
    itemCount: Int,
    headerCount: Int,
    itemKeyAt: ((Int) -> String?)?,
): Boolean {
    if (savedKey == null) return true
    val top = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String
    if (top == savedKey) return true
    return (0 until itemCount).none { itemKeyAt?.invoke(it) == savedKey }
}

/**
 * The row to remember: the first one whose top is inside the viewport, with a
 * negative offset that places it back below the top edge.
 */
internal fun currentAnchor(
    listState: androidx.compose.foundation.lazy.LazyListState,
): Triple<Int, Int, String?>? {
    val info = listState.layoutInfo
    val anchor = info.visibleItemsInfo.firstOrNull { it.offset >= info.viewportStartOffset }
        ?: info.visibleItemsInfo.firstOrNull()
        ?: return null
    return Triple(
        anchor.index,
        -(anchor.offset - info.viewportStartOffset),
        anchor.key as? String,
    )
}

object FeedFade {
    val state = androidx.compose.runtime.mutableStateOf(1f)
    var alpha: Float
        get() = state.value
        set(value) { state.value = value }
}

object FeedScroll {
    /** Set while the app moves the list itself, so it is not read as a drag. */
    var navigating = false
}

/** Fades out, moves to a row, and fades back in. */
internal suspend fun crossFadeTo(
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
    offset: Int = 0,
) {
    androidx.compose.animation.core.animate(
        1f,
        0f,
        animationSpec = androidx.compose.animation.core.tween(170),
    ) { value, _ -> FeedFade.alpha = value }
    FeedFade.alpha = 0f
    val target = index.coerceAtLeast(0)
    listState.scrollToItem(target)
    if (offset != 0) {
        // Row first, then the offset, for the same reason the restore does it in
        // two steps: an offset asked for in the same call as the row is clamped by
        // rows that have not been measured yet, and the jump lands a little off.
        kotlinx.coroutines.delay(48)
        listState.scrollToItem(target, offset)
    }
    kotlinx.coroutines.delay(16)
    androidx.compose.animation.core.animate(
        0f,
        1f,
        animationSpec = androidx.compose.animation.core.tween(220),
    ) { value, _ -> FeedFade.alpha = value }
    FeedFade.alpha = 1f
}
