package dev.venus.embr.ui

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
 * The initial index on a `LazyListState` only applies on the first layout, so a
 * feed that starts empty loses it. This waits for rows, scrolls once, and only
 * then starts recording, which also stops the first `(0, 0)` emission from
 * overwriting the saved row before the restore runs.
 */
@androidx.compose.runtime.Composable
fun RememberPosition(
    key: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    itemCount: Int,
    itemKeyAt: ((Int) -> String?)? = null,
) {
    val saved = androidx.compose.runtime.remember(key, listState) {
        dev.venus.embr.data.AppCache.positions[key]
    }
    // The row that was at the top is remembered by identity. Rows change height
    // when pictures arrive, so an index plus a pixel offset lands half a post
    // away; the post itself does not move.
    val savedKey = androidx.compose.runtime.remember(key, listState) {
        dev.venus.embr.data.AppCache.topKeys[key]
    }
    val restored = androidx.compose.runtime.remember(key, listState) {
        androidx.compose.runtime.mutableStateOf(false)
    }

    androidx.compose.runtime.LaunchedEffect(key, itemCount) {
        if (!restored.value && itemCount > 0) {
            val byKey = savedKey?.let { wanted ->
                (0 until itemCount).firstOrNull { itemKeyAt?.invoke(it) == wanted }
            }
            if (byKey != null) {
                listState.scrollToItem(byKey)
                android.util.Log.i("Embr", "restored $key to row $byKey of $itemCount by key")
            } else if (saved != null && saved.first > 0 && saved.first < itemCount) {
                listState.scrollToItem(saved.first, saved.second)
                android.util.Log.i("Embr", "restored $key to row ${saved.first} of $itemCount")
            }
            restored.value = true
        }
    }

    androidx.compose.runtime.LaunchedEffect(key, listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { position ->
            if (restored.value) {
                val current = dev.venus.embr.data.AppCache.positions[key]
                if (current != position) dev.venus.embr.data.AppCache.positions[key] = position
                val top = itemKeyAt?.invoke(position.first)
                if (top != null && dev.venus.embr.data.AppCache.topKeys[key] != top) {
                    dev.venus.embr.data.AppCache.topKeys[key] = top
                }
            }
        }
    }
}
