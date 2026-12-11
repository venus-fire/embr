package dev.venus.embr.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import kotlinx.coroutines.launch

/**
 * The blogs this account follows. Tapping one opens it; the list is paged by
 * offset in fifties, which is what the endpoint allows without a cursor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowingScreen(
    positionKey: String = "following",
    api: TumblrApi,
    session: Session,
    listState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var blogs by remember(session.token) { mutableStateOf(AppCache.following.value) }
    var total by remember(session.token) { mutableStateOf(AppCache.followingTotal.value) }
    var loading by remember(session.token) { mutableStateOf(blogs.isEmpty()) }
    var loadingMore by remember(session.token) { mutableStateOf(false) }
    var exhausted by remember(session.token) { mutableStateOf(false) }
    var error by remember(session.token) { mutableStateOf<String?>(null) }
    var attempt by remember(session.token) { mutableStateOf(0) }
    var refreshing by remember(session.token) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val openBlog = LocalOpenBlog.current


    RememberPosition(positionKey, listState, blogs.size)

    LaunchedEffect(session.token, attempt) {
        if (attempt == 0 && AppCache.following.value.isNotEmpty()) {
            blogs = AppCache.following.value
            total = AppCache.followingTotal.value
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        exhausted = false
        try {
            val page = api.following(session)
            blogs = page.blogs
            total = page.total
            AppCache.following.value = page.blogs
            AppCache.followingTotal.value = page.total
            exhausted = page.blogs.isEmpty()
        } catch (failure: Exception) {
     failure.rethrowIfCancelled()
            error = failure.message ?: "could not load the list"
        }
        loading = false
        refreshing = false
    }

    fun loadMore() {
        if (loadingMore || exhausted) return
        loadingMore = true
        scope.launch {
            try {
                val page = api.following(session, offset = blogs.size)
                val known = blogs.mapTo(HashSet()) { it.name }
                val fresh = page.blogs.filter { it.name !in known }
                blogs = blogs + fresh
                exhausted = fresh.isEmpty()
            } catch (failure: Exception) {
     failure.rethrowIfCancelled()
                error = failure.message ?: "could not load more"
            }
            loadingMore = false
        }
    }

    LaunchedEffect(listState, blogs.size, exhausted) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (!exhausted && !loadingMore && blogs.isNotEmpty() && last >= blogs.size - 4) {
                    loadMore()
                }
            }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            attempt++
        },
        modifier = modifier.fillMaxSize().revealNavBarOnPull(),
    ) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            blogs.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Not following anyone yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error ?: "Blogs you follow show up here.",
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
                                text = "Following",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = if (total > 0) "$total blogs" else "Blogs you follow",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }

                items(blogs.size) { index ->
                    val blog = blogs[index]
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openBlog(blog.name) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = blog.title.ifBlank { blog.name },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = blog.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val description = htmlToText(blog.description)
                                    .replace("\n", " ")
                                    .trim()
                                if (description.isNotBlank()) {
                                    Text(
                                        text = description.take(100),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (index < blogs.size - 1) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        }
                    }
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
                                text = "That is everyone",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
