package dev.venus.embr.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.InteractionIndex
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.launch

/**
 * Everything this account has liked, newest first. The order is Tumblr's, which
 * is by when you liked it rather than when it was posted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikesScreen(
    positionKey: String = "likes",
    api: TumblrApi,
    session: Session,
    listState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var posts by remember(session.token) { mutableStateOf(AppCache.likes.value) }
    var total by remember(session.token) { mutableStateOf(AppCache.likesTotal.value) }
    var loading by remember(session.token) { mutableStateOf(posts.isEmpty()) }
    var loadingMore by remember(session.token) { mutableStateOf(false) }
    var exhausted by remember(session.token) { mutableStateOf(false) }
    var error by remember(session.token) { mutableStateOf<String?>(null) }
    var attempt by remember(session.token) { mutableStateOf(0) }
    var refreshing by remember(session.token) { mutableStateOf(false) }
    var openPost by remember(session.token) { mutableStateOf<TumblrPost?>(null) }

    val scope = rememberCoroutineScope()
    val cache = remember(api) { BlogColorCache(api) }
    val actions = rememberPostActions(api, session)
    TrackTopLevelScroll(listState)
    RememberPosition(positionKey, listState, posts.size)
    val detailHost = LocalDetailHost.current
    LaunchedEffect(openPost) { detailHost.isOpen = openPost != null }
    LaunchedEffect(posts) { cache.load(posts.map { it.blogName }.distinct(), session) }

    LaunchedEffect(session.token, attempt) {
        if (attempt == 0 && AppCache.likes.value.isNotEmpty()) {
            posts = AppCache.likes.value
            total = AppCache.likesTotal.value
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        exhausted = false
        try {
            val page = api.likes(session)
            page.posts.forEach { InteractionIndex.markLiked(it.idString.ifEmpty { it.id.toString() }, true) }
            posts = page.posts
            total = page.total
            AppCache.likes.value = page.posts
            AppCache.likesTotal.value = page.total
            exhausted = page.posts.isEmpty()
        } catch (failure: Exception) {
     failure.rethrowIfCancelled()
            error = failure.message ?: "could not load likes"
        }
        loading = false
        refreshing = false
    }

    fun loadMore() {
        if (loadingMore || exhausted) return
        loadingMore = true
        scope.launch {
            try {
                val page = api.likes(session, offset = posts.size)
                page.posts.forEach { InteractionIndex.markLiked(it.idString.ifEmpty { it.id.toString() }, true) }
                val known = posts.mapTo(HashSet()) { it.idString.ifEmpty { it.id.toString() } }
                val fresh = page.posts.filter { (it.idString.ifEmpty { it.id.toString() }) !in known }
                posts = posts + fresh
                exhausted = fresh.isEmpty()
            } catch (failure: Exception) {
     failure.rethrowIfCancelled()
                error = failure.message ?: "could not load more"
            }
            loadingMore = false
        }
    }

    LaunchedEffect(listState, posts.size, exhausted) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (!exhausted && !loadingMore && posts.isNotEmpty() && last >= posts.size - 2) {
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
                        text = "Nothing liked yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error ?: "Posts you like collect here, whether you liked them in Embr or in the " +
                        "Tumblr app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { attempt++ }) { Text("Try again") }
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                Text(
                                    text = "Likes",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                Text(
                                    text = if (total > 0) "$total liked posts" else "Liked posts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    item {
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }

                    items(posts, key = { it.idString.ifEmpty { it.id.toString() } }) { post ->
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
                            onClick = { openPost = post },
                        )
                    }

                    item {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                loadingMore -> CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.height(26.dp),
                                )

                                exhausted -> Text(
                                    text = "That is every like",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            AppCache.likes.value = remaining
                        },
                    )
                }
            }
        }
    }
}
