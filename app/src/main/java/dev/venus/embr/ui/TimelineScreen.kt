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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.InteractionIndex
import dev.venus.embr.data.BlogInfo
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost

private sealed interface FeedState {
    data object Loading : FeedState
    data class Ready(val blog: BlogInfo?, val posts: List<TumblrPost>, val total: Int) : FeedState
    data class Failed(val message: String) : FeedState
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun TimelineScreen(
    onMessageBlog: ((String) -> Unit)? = null,
    api: TumblrApi,
    session: Session,
    blog: String,
    signedInAs: String = "",
    listState: LazyListState = rememberLazyListState(),
    titleFallback: String = "",
    onOpenLikes: (() -> Unit)? = null,
    onOpenFollowing: (() -> Unit)? = null,
    onMessage: (() -> Unit)? = null,
    blogChoices: List<String> = emptyList(),
    onChooseBlog: ((String) -> Unit)? = null,
    allowPosting: Boolean = false,
    positionKey: String = "blog:" + blog,
    modifier: Modifier = Modifier,
) {
    var showNewPost by remember { mutableStateOf(false) }
    var sendTarget by remember { mutableStateOf<TumblrPost?>(null) }
    var state by remember(blog) {
        val cached = AppCache.timeline(blog)
        mutableStateOf(if (cached.isEmpty()) FeedState.Loading else FeedState.Ready(null, cached, cached.size))
    }
    var attempt by remember(blog) { mutableStateOf(0) }
    val cache = remember(api) { BlogColorCache(api) }
    var openPost by remember(blog) { mutableStateOf<TumblrPost?>(null) }
    val detailHost = LocalDetailHost.current
    LaunchedEffect(openPost) { detailHost.isOpen = openPost != null }
    val actions = rememberPostActions(api, session)
    TrackTopLevelScroll(listState)
    val scope = rememberCoroutineScope()
    var loadingMore by remember(blog) { mutableStateOf(false) }
    var exhausted by remember(blog) { mutableStateOf(false) }

    var refreshing by remember(blog) { mutableStateOf(false) }

    LaunchedEffect(blog) { cache.load(listOf(blog), session) }

    // Switching blogs from the title menu must not leave the reader halfway down
    // a different blog's timeline. This has to remember the blog it last saw:
    // the effect also runs on the first composition after a tab switch, and a
    // plain LaunchedEffect(blog) therefore jumped the reader back to the top
    // every time they returned to the tab.
    var lastBlog by remember { mutableStateOf(blog) }
    LaunchedEffect(blog) {
        if (blog != lastBlog) {
            listState.scrollToItem(0)
            lastBlog = blog
        }
    }

    // A reblog marks this blog as stale. Keyed on the mark as well as the blog so
    // it fires both when the tab is opened and when a reblog lands while the
    // reader is already on it. Nothing is fetched for a tab that is not composed.
    val staleMark = AppCache.revisions[blog]
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val settings = remember(appContext) { dev.venus.embr.data.AppSettings(appContext) }
    val blocked = settings.blockedTags
    val readyPosts = (state as? FeedState.Ready)?.posts.orEmpty()
    val visiblePosts = remember(readyPosts, blocked) {
        if (blocked.isEmpty()) readyPosts else readyPosts.filter { post ->
            post.tags.none { tag -> blocked.any { it.equals(tag, ignoreCase = true) } }
        }
    }

    // Remember where the reader is, keyed by the destination so My blog and a
    // blog opened from a card keep separate places.
    RememberPosition(positionKey, listState, visiblePosts.size, headerCount = 1) { index ->
        visiblePosts.getOrNull(index)?.idString?.ifEmpty { null }
    }

    LaunchedEffect(blog, staleMark) {
        if ((staleMark ?: 0) > 0) {
            AppCache.revisions[blog] = 0
            AppCache.timelines.remove(blog)
            attempt++
        }
    }

    LaunchedEffect(blog, attempt) {
        val cached = AppCache.timeline(blog)
        if (attempt == 0 && cached.isNotEmpty()) {
            state = FeedState.Ready(null, cached, cached.size)
            refreshing = false
            return@LaunchedEffect
        }
        // Keep the current feed on screen during a refresh, so the whole view
        // does not flash back to a spinner.
        if (state !is FeedState.Ready) state = FeedState.Loading
        state = try {
            val page = api.blogPosts(blog, session = session)
            if (blog == session.blogName) InteractionIndex.recordReblogs(page.posts)
            AppCache.putTimeline(blog, page.posts)
            // Keep the rows already loaded below the fresh top of the feed.
            val before = (state as? FeedState.Ready)?.posts.orEmpty()
            val freshIds = page.posts.mapTo(HashSet()) { it.idString.ifEmpty { it.id.toString() } }
            val kept = before.filter { (it.idString.ifEmpty { it.id.toString() }) !in freshIds }
            FeedState.Ready(page.blog, page.posts + kept, page.totalPosts)
        } catch (error: Exception) {
     error.rethrowIfCancelled()
            // A refresh that fails over posts already on screen keeps the posts.
            // Showing a failure over content the reader can still use is worse
            // than a stale list, and a reblog can land while this request is out.
            val shown = (state as? FeedState.Ready)?.posts.orEmpty()
            if (shown.isNotEmpty()) {
                android.util.Log.w("Embr", "refresh kept old posts: ${error.message}")
                FeedState.Ready((state as? FeedState.Ready)?.blog, shown, shown.size)
            } else {
                FeedState.Failed(error.message ?: error::class.simpleName ?: "request failed")
            }
        }
        refreshing = false
    }

    fun loadMore() {
        val current = state as? FeedState.Ready ?: return
        if (loadingMore || exhausted) return
        loadingMore = true
        scope.launch {
            runCatching { api.blogPosts(blog, offset = current.posts.size, session = session) }
                .onSuccess { page ->
                    val known = current.posts.mapTo(HashSet()) {
                        it.idString.ifEmpty { it.id.toString() }
                    }
                    val fresh = page.posts.filter {
                        (it.idString.ifEmpty { it.id.toString() }) !in known
                    }
                    exhausted = fresh.isEmpty()
                    val merged = current.posts + fresh
                    state = FeedState.Ready(current.blog ?: page.blog, merged, page.totalPosts)
                    AppCache.putTimeline(blog, merged)
                    dev.venus.embr.data.CacheWriter.saveNow()
                }
            loadingMore = false
        }
    }

    LaunchedEffect(listState, state, exhausted) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                val count = (state as? FeedState.Ready)?.posts?.size ?: 0
                if (!exhausted && !loadingMore && count > 0 && last >= count - 2) {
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
            },
            modifier = Modifier.fillMaxSize().revealNavBarOnPull(),
        ) {
        when (val current = state) {
            is FeedState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            is FeedState.Failed -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Could not load $blog",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { attempt++ }) { Text("Try again") }
            }

            is FeedState.Ready -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = FeedFade.alpha },
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    BlogHeader(
                        blog = current.blog,
                        total = current.total,
                        loaded = visiblePosts.size,
                        signedInAs = signedInAs,
                        fallbackName = titleFallback.ifBlank { blog },
                        onOpenLikes = onOpenLikes,
                        onOpenFollowing = onOpenFollowing,
                        onMessage = onMessageBlog?.let { send ->
                            { send(current.blog?.name?.ifBlank { blog } ?: blog) }
                        },
                        blogChoices = blogChoices,
                        onChooseBlog = onChooseBlog,
                        followApi = api,
                        followSession = session,
                        onNewPost = if (allowPosting) {
                            { showNewPost = true }
                        } else {
                            null
                        },
                    )
                }
                items(visiblePosts, key = { it.idString.ifEmpty { it.id.toString() } }) { post ->
                    PostCard(
                        post = post,
                        colors = cardColors(
                            blog = post.blogName.ifBlank { blog },
                            theme = cache.themeOf(post.blogName.ifBlank { blog }),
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
                        if (loadingMore) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.height(26.dp),
                            )
                        }
                    }
                }
            }
        }
        }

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
                        onDeleted = { id ->
                            val current = state as? FeedState.Ready
                            if (current != null) {
                                val remaining = current.posts.filterNot {
                                    it.idString.ifEmpty { it.id.toString() } == id
                                }
                                state = current.copy(posts = remaining)
                                AppCache.putTimeline(blog, remaining)
                            }
                        },
                        colors = cardColors(
                            blog = shown.blogName.ifBlank { blog },
                            theme = cache.themeOf(shown.blogName.ifBlank { blog }),
                            base = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                        api = api,
                        session = session,
                        actions = actions,
                        onBack = { openPost = null },
                    )
                }
            }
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

    if (showNewPost) {
        NewPostDialog(
            api = api,
            session = session,
            onDismiss = { showNewPost = false },
            onPosted = {
                showNewPost = false
                // Drop the cached copy so the new post is fetched, not guessed.
                AppCache.putTimeline(blog, emptyList())
                attempt++
            },
        )
    }
}

@Composable
fun BlogHeader(
    blog: BlogInfo?,
    total: Int,
    loaded: Int = 0,
    signedInAs: String,
    fallbackName: String = "",
    onOpenLikes: (() -> Unit)? = null,
    onOpenFollowing: (() -> Unit)? = null,
    onMessage: (() -> Unit)? = null,
    blogChoices: List<String> = emptyList(),
    onChooseBlog: ((String) -> Unit)? = null,
    onNewPost: (() -> Unit)? = null,
    followApi: TumblrApi? = null,
    followSession: Session? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable(enabled = blogChoices.isNotEmpty() && onChooseBlog != null) {
                            menuOpen = true
                        },
                ) {
                    // The blog this tab is showing, so a switch is visible
                    // without reading the name.
                    val selectedBlog = blog?.name?.ifBlank { null } ?: fallbackName
                    if (selectedBlog.isNotBlank()) {
                        Box(Modifier.padding(end = 10.dp)) {
                            BlogAvatar(blog = selectedBlog, size = 32.dp)
                        }
                    }
                    Text(
                        text = blog?.title?.ifBlank { null }
                            ?: blog?.name?.ifBlank { null }
                            ?: fallbackName,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (blogChoices.isNotEmpty() && onChooseBlog != null) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = "Switch blog",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    for (choice in blogChoices) {
                        DropdownMenuItem(
                            text = { Text(choice) },
                            onClick = {
                                menuOpen = false
                                onChooseBlog?.invoke(choice)
                            },
                        )
                    }
                }
            }
            val followBlog = blog?.name?.ifBlank { null } ?: fallbackName
            if (followApi != null && followSession != null && followBlog.isNotBlank()) {
                Box(Modifier.padding(start = 10.dp)) {
                    FollowButton(
                        api = followApi,
                        session = followSession,
                        blog = followBlog,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (onNewPost != null) {
                IconButton(onClick = onNewPost) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "New post",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onOpenLikes != null) {
                IconButton(onClick = onOpenLikes) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = "My likes",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onMessage != null) {
                Hint(tip = "Message this blog in the Messages tab") {
                IconButton(onClick = onMessage) {
                    Icon(
                        imageVector = Icons.Filled.Email,
                        contentDescription = "Message this blog",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                }
            }
            if (onOpenFollowing != null) {
                IconButton(onClick = onOpenFollowing) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = "Following",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            text = buildString {
                // blog.url comes back as www.tumblr.com/blog/view/<name> on the v2
                // API, which is noise in a header. The canonical host is shorter.
                append(blog?.name?.takeIf { it.isNotBlank() }?.let { "$it.tumblr.com" }
                    ?: blog?.url?.removePrefix("https://")?.removePrefix("http://")?.removeSuffix("/")
                    ?: "")
                // What is on the phone, not what the blog holds. The old line read
                // the blog's own post count, which is not what the feed shows.
                if (loaded > 0) append("   ·   $loaded posts loaded")
                if (signedInAs.isNotBlank()) append("   ·   as $signedInAs")
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    }
}
