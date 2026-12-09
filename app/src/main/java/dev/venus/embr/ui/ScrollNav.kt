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
