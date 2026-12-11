package dev.venus.embr.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import coil.compose.AsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.UpdateState
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.launch

/**
 * The signed-in dashboard: posts from every blog she follows, which is the one
 * feed the consumer key alone cannot produce. Pagination is an explicit button
 * rather than an infinite scroll, so a slow network shows as a button rather
 * than as an empty screen at the end.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun DashboardScreen(
    positionKey: String = "dashboard",
    api: TumblrApi,
    session: Session,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    var posts by remember(session.token) { mutableStateOf(AppCache.dashboard.value) }
    var loading by remember(session.token) { mutableStateOf(posts.isEmpty()) }
    var loadingMore by remember(session.token) { mutableStateOf(false) }
    var exhausted by remember(session.token) { mutableStateOf(false) }
    var error by remember(session.token) { mutableStateOf<String?>(null) }
    var attempt by remember(session.token) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val cache = remember(api) { BlogColorCache(api) }
    var openPost by remember(session.token) { mutableStateOf<TumblrPost?>(null) }
    var sendTarget by remember { mutableStateOf<TumblrPost?>(null) }
    var searching by remember { mutableStateOf(false) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val settings = remember(session.token, appContext) {
        dev.venus.embr.data.AppSettings(appContext)
    }
    val blocked = settings.blockedTags
    // Posts carrying a blocked tag never reach the list.
    val hideSeen = settings.hideSeenPosts
    // What was already seen when the toggle was switched on. Recording carries on
    // while it is on, but those new views only take effect the next time it is
    // switched on, so rows never disappear under the reader's finger.
    var hiddenIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(hideSeen) {
        hiddenIds = if (hideSeen) {
            AppCache.seenPosts.filterValues { it }.keys.toSet()
        } else {
            emptySet()
        }
    }
    val visiblePosts = remember(posts, blocked, hideSeen, hiddenIds) {
        posts.filter { post ->
            val unblocked = blocked.isEmpty() || post.tags.none { tag ->
                blocked.any { it.equals(tag, ignoreCase = true) }
            }
            val unseen = !hideSeen || (post.idString.ifEmpty { post.id.toString() }) !in hiddenIds
            unblocked && unseen
        }
    }
    val detailHost = LocalDetailHost.current
    // A notification tap names a post; open it once the feed is ready.
    LaunchedEffect(session.token) {
        val request = PostOpener.request ?: return@LaunchedEffect
        PostOpener.request = null
        runCatching { api.post(request.first, request.second, session) }
            .getOrNull()
            ?.let { openPost = it }
            ?: run {
                // Not every activity item points at a post that can be fetched:
                // follows, asks and mentions have no post, and a deleted one cannot
                // be read. The tab that shows the item is the useful place to land.
                dev.venus.embr.data.Notify.Route.send("activity")
            }
    }
    LaunchedEffect(openPost) { detailHost.isOpen = openPost != null }
    val actions = rememberPostActions(api, session)
    val cardSettings = LocalSettings.current
    TrackTopLevelScroll(listState)
    val headerRows = if (cardSettings != null && UpdateState.release != null) 2 else 1
    RememberPosition(positionKey, listState, visiblePosts.size, headerRows) { index ->
        visiblePosts.getOrNull(index)?.idString?.ifEmpty { null }
    }

    var refreshing by remember(session.token) { mutableStateOf(false) }


    LaunchedEffect(posts) {
        cache.load(posts.map { it.blogName }.distinct(), session)
    }

    // A post counts as seen once it has been on screen, which is what the toggle
    // hides. Recording only the visible rows keeps the set to what was looked at.
    // A post is recorded once it has been scrolled all the way past. Its row
    // disappears above the top edge, so the keys are collected while the rows are
    // visible and written when the first visible row moves beyond them.
    LaunchedEffect(listState) {
        val keyByIndex = mutableMapOf<Int, String>()
        snapshotFlow {
            val info = listState.layoutInfo
            val rows = info.visibleItemsInfo.map { it.index to (it.key as? String) }
            rows to listState.firstVisibleItemIndex
        }.collect { (rows, first) ->
            rows.forEach { (index, key) -> if (key != null) keyByIndex[index] = key }
            val passed = keyByIndex.filterKeys { it < first }.values
            var changed = false
            passed.forEach { id ->
                if (AppCache.seenPosts[id] != true) {
                    AppCache.seenPosts[id] = true
                    changed = true
                }
            }
            if (changed) {
                AppCache.seenVersion.value += 1
                dev.venus.embr.data.CacheWriter.saveNow()
                keyByIndex.keys.removeAll { it < first }
            }
        }
    }

    LaunchedEffect(session.token, attempt) {
        // Switching tabs must not refetch what is already loaded.
        if (attempt == 0 && AppCache.dashboard.value.isNotEmpty()) {
            posts = AppCache.dashboard.value
            loading = false
            refreshing = false
            return@LaunchedEffect
        }
        // A refresh keeps the current cards on screen; only a first load, with
        // nothing cached, shows the spinner.
        loading = posts.isEmpty()
        error = null
        exhausted = false
        try {
            val page = api.dashboard(session)
            android.util.Log.i(
                "Embr",
                "dashboard: ${page.size} posts, ${page.map { it.blogName }.distinct().size} blogs, " +
                    page.map { it.blogName }.distinct().take(6).joinToString(","),
            )
            // A refresh replaces the top of the feed, not the whole thing. The
            // reader may be hundreds of rows down and those rows have to survive,
            // or the position and the post count collapse to one page.
            val freshIds = page.mapTo(HashSet()) { it.idString.ifEmpty { it.id.toString() } }
            val kept = posts.filter { (it.idString.ifEmpty { it.id.toString() }) !in freshIds }
            posts = page + kept
            AppCache.dashboard.value = posts
            dev.venus.embr.data.CacheWriter.saveNow()
            exhausted = page.isEmpty() && posts.isEmpty()
        } catch (failure: Exception) {
     failure.rethrowIfCancelled()
            error = readableFailure(failure)
        }
        loading = false
        // Cleared here, not by watching a flag: with cards on screen the feed
        // never goes back to a loading state, and the spinner hung forever.
        refreshing = false
    }

    fun loadMore() {
        if (loadingMore || exhausted) return
        loadingMore = true
        scope.launch {
            try {
                val page = api.dashboard(session, offset = posts.size)
                val known = posts.mapTo(HashSet()) { it.idString.ifEmpty { it.id.toString() } }
                val fresh = page.filter { (it.idString.ifEmpty { it.id.toString() }) !in known }
                posts = posts + fresh
                // Every loaded page has to reach the cache: the reader's saved
                // position points into this list after a restart.
                AppCache.dashboard.value = posts
                dev.venus.embr.data.CacheWriter.saveNow()
                exhausted = fresh.isEmpty()
            } catch (failure: Exception) {
     failure.rethrowIfCancelled()
                error = failure.message ?: "could not load more"
            }
            loadingMore = false
        }
    }

    // Infinite scroll: when the second-to-last card is visible, fetch the next
    // page. The button at the end stays for the case where this does not fire.
    LaunchedEffect(listState, posts.size, exhausted) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (!exhausted && !loadingMore && posts.isNotEmpty() && last >= posts.size - 3) {
                    loadMore()
                }
            }
    }

    Box(modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                attempt++
                // A pull is also the moment to look for a new release, so an
                // update shows up without waiting for the next launch.
                if (cardSettings != null) {
                    scope.launch {
                        UpdateState.check(cardSettings, dev.venus.embr.BuildConfig.VERSION_NAME)
                    }
                }
            },
            modifier = Modifier.fillMaxSize().revealNavBarOnPull(),
        ) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            posts.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Nothing on your dashboard",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error ?: "No posts came back. Follow a few blogs and try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { attempt++ }) { Text("Try again") }
            }

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = FeedFade.alpha },
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (cardSettings != null && UpdateState.release != null) {
                    item {
                        UpdateCard(
                            settings = cardSettings,
                            currentVersion = dev.venus.embr.BuildConfig.VERSION_NAME,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                item {
                    val openSettings = LocalOpenSettings.current
                    Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Dashboard",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            Hint(
                                tip = if (hideSeen) {
                                    "Showing posts you have not scrolled past. Hold to change."
                                } else {
                                    "Hide posts you have already scrolled past"
                                },
                            ) {
                            IconButton(onClick = {
                                val live = settings
                                live.hideSeenPosts = !live.hideSeenPosts
                            }) {
                                Icon(
                                    imageVector = if (hideSeen) {
                                        Icons.Filled.VisibilityOff
                                    } else {
                                        Icons.Filled.Visibility
                                    },
                                    contentDescription = if (hideSeen) {
                                        "Showing unseen posts only"
                                    } else {
                                        "Hide posts already seen"
                                    },
                                    tint = if (hideSeen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            }
                            Hint(tip = "Search this feed or all of Tumblr") {
                            IconButton(onClick = { searching = true }) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = "Search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            }
                            IconButton(onClick = { openSettings() }) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Settings",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = buildString {
                                append("${visiblePosts.size} posts loaded")
                                if (session.userName.isNotBlank()) append("   ·   as ${session.userName}")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }

                items(visiblePosts, key = { it.idString.ifEmpty { it.id.toString() } }) { post ->
                    PostCard(
                        post = post,
                        showBlog = true,
                        colors = cardColors(
                            blog = post.blogName,
                            theme = cache.themeOf(post.blogName),
                            base = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                        liked = actions.isLiked(post),
                        onLike = { actions.toggleLike(post) },
                        actions = actions,
                        onDoubleTap = { actions.toggleLike(post) },
                        onSend = { sendTarget = post },
                        onClick = { openPost = post },
                    )
                }

                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        when {
                            loadingMore -> CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.height(28.dp),
                            )

                            exhausted -> Text(
                                text = "That is the end of the dashboard",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            else -> TextButton(onClick = { loadMore() }) { Text("Load more") }
                        }
                    }
                }
            }
        }
        }

        if (searching) {
            Surface(color = MaterialTheme.colorScheme.background) {
                SearchScreen(
                    api = api,
                    session = session,
                    loaded = posts,
                    actions = actions,
                    onOpenPost = { post ->
                        searching = false
                        openPost = post
                    },
                    onClose = { searching = false },
                )
            }
        }

        sendTarget?.let { target ->
            SendPostDialog(
                api = api,
                session = session,
                post = target,
                onClose = { sendTarget = null },
            )
        }

        // The detail screen slides in over the feed rather than replacing it, so
        // the list is still underneath during the transition and back out again.
        val detail = openPost
        var lastDetail by remember { mutableStateOf<TumblrPost?>(null) }
        if (detail != null) lastDetail = detail

        AnimatedVisibility(
            visible = detail != null,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        ) {
            val shown = detail ?: lastDetail
            if (shown != null) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    PostDetailScreen(
                        post = shown,
                        colors = cardColors(
                            blog = shown.blogName,
                            theme = cache.themeOf(shown.blogName),
                            base = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                        api = api,
                        session = session,
                        actions = actions,
                        onBack = { openPost = null },
                        onDeleted = { id ->
                            val remaining = posts.filterNot {
                                it.idString.ifEmpty { it.id.toString() } == id
                            }
                            posts = remaining
                            AppCache.dashboard.value = remaining
                        },
                    )
                }
            }
        }
    }
}

/**
 * A reason a person can act on. A serialization failure means Tumblr sent a
 * shape this build does not know, which is worth saying plainly; the raw parser
 * message goes to logcat instead of the screen.
 */
internal fun readableFailure(failure: Throwable): String {
    android.util.Log.w("Embr", "feed failed: ${failure::class.java.simpleName}: ${failure.message}")
    return when (failure) {
        is kotlinx.serialization.SerializationException ->
            "Tumblr sent something this build could not read. Updating may fix it."
        is java.io.IOException -> "Could not reach Tumblr. Check the connection."
        else -> failure.message ?: failure::class.java.simpleName ?: "request failed"
    }
}
