package dev.venus.embr.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.venus.embr.data.ActivityItem
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The activity feed: what happened on her posts, read from
 * `/v2/blog/{blog}/notifications`, which is the endpoint behind the Tumblr
 * app's Activity tab. Rollups are on, so fifty likes arrive as one line.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ActivityScreen(
    positionKey: String = "activity",
    api: TumblrApi,
    session: Session,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val blog = session.blogName.ifBlank { "" }
    val cache = remember(api) { BlogColorCache(api) }

    var feed by remember(blog) { mutableStateOf(AppCache.activity.value) }
    var loading by remember(blog) { mutableStateOf(feed.isEmpty()) }
    var error by remember(blog) { mutableStateOf<String?>(null) }
    var nextBefore by remember(blog) { mutableStateOf<Long?>(null) }
    var attempt by remember(blog) { mutableStateOf(0) }
    var loadingMore by remember(blog) { mutableStateOf(false) }
    var openPost by remember(blog) { mutableStateOf<TumblrPost?>(null) }
    var openingId by remember(blog) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val detailHost = LocalDetailHost.current
    LaunchedEffect(openPost) { detailHost.isOpen = openPost != null }
    val actions = rememberPostActions(api, session)

    var refreshing by remember(blog) { mutableStateOf(false) }

    LaunchedEffect(blog, attempt) {
        if (blog.isBlank()) {
            error = "No blog name on this account."
            loading = false
            return@LaunchedEffect
        }
        if (attempt == 0 && AppCache.activity.value.isNotEmpty()) {
            feed = AppCache.activity.value
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            val page = api.activity(blog, session)
            feed = page.items
            nextBefore = page.nextBefore
            AppCache.activity.value = page.items
        } catch (failure: Exception) {
     failure.rethrowIfCancelled()
            error = failure.message ?: "could not load activity"
        }
        loading = false
        refreshing = false
    }

    fun loadMoreFeed() {
        if (loadingMore || nextBefore == null) return
        loadingMore = true
        scope.launch {
            runCatching { api.activity(blog, session, before = nextBefore) }
                .onSuccess { page ->
                    feed = feed + page.items
                    nextBefore = page.nextBefore
                    AppCache.activity.value = feed
                }
                .onFailure { error = it.message }
            loadingMore = false
        }
    }

    // The background check pushes new items into the cache. Take them while the
    // reader is at the top; further down, a pull brings them in so the list does
    // not jump under their finger.
    val revision = AppCache.activityRevision.value
    LaunchedEffect(revision) {
        if (revision > 0 && listState.firstVisibleItemIndex <= 1) {
            feed = AppCache.activity.value
        }
    }

    RememberPosition(positionKey, listState, feed.size)

    LaunchedEffect(listState, feed.size, nextBefore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (feed.isNotEmpty() && last >= feed.size) loadMoreFeed()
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

            feed.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No activity yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error ?: "Likes, replies and reblogs on your posts show up here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { attempt++ }) { Text("Try again") }
            }

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                item {
                    val newCount = feed.count { it.unread && AppCache.readActivity[it.id] != true }
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Activity",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    feed.filter { it.unread }
                                        .forEach { AppCache.readActivity[it.id] = true }
                                    dev.venus.embr.data.CacheWriter.saveNow()
                                },
                                enabled = newCount > 0,
                            ) { Text("Clear new") }
                        }
                        Text(
                            text = if (newCount > 0) "$newCount new · $blog" else blog,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }

                items(feed.size) { index ->
                    val item = feed[index]
                    Column {
                    ActivityRow(
                        item = item,
                        accent = accentFor(
                            blog = item.fromBlog.ifBlank { item.targetBlog },
                            theme = cache.themeOf(item.fromBlog.ifBlank { item.targetBlog }),
                            base = MaterialTheme.colorScheme.background,
                        ),
                        opening = openingId == item.id,
                        onClick = {
                            // Opening it is what clears the dot, whether or not the
                            // post itself can be fetched.
                            if (item.unread) {
                                AppCache.readActivity[item.id] = true
                                dev.venus.embr.data.CacheWriter.saveNow()
                            }
                            val postId = item.targetPostId.ifBlank { item.postId }
                            val postBlog = item.targetBlog.ifBlank { blog }
                            if (postId.isBlank()) return@ActivityRow
                            openingId = item.id
                            scope.launch {
                                val post = runCatching { api.post(postBlog, postId, session) }.getOrNull()
                                openingId = null
                                if (post != null) openPost = post
                            }
                        },
                    )
                    if (index < feed.size - 1) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                    }
                }

                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        when {
                            loadingMore -> CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.height(24.dp),
                            )

                            nextBefore == null -> Text(
                                text = "That is the whole feed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            else -> TextButton(onClick = { loadMoreFeed() }) { Text("Load more") }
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
                    )
                }
            }
        }
    }
}

private fun activityIcon(type: String): ImageVector = when (type) {
    "like" -> Icons.Filled.Favorite
    "reblog_naked", "reblog_with_content", "post_attribution" -> Icons.Filled.Repeat
    "reply", "reply_to_comment", "conversational_note", "mention_in_reply", "mention_in_post" -> Icons.Filled.ChatBubble
    "follow", "new_group_blog_member" -> Icons.Filled.PersonAdd
    "milestone_post", "poll_ended" -> Icons.Filled.Star
    else -> Icons.Filled.Info
}

private fun activityText(item: ActivityItem): String = when (item.type) {
    "like" -> "liked your post"
    "reblog_naked" -> "reblogged your post"
    "reblog_with_content" -> "reblogged with a comment"
    "reply", "reply_to_comment" -> "replied to your post"
    "conversational_note" -> "commented on a post you follow"
    "follow" -> "followed you"
    "mention_in_reply", "mention_in_post" -> "mentioned you"
    "ask" -> "sent you an ask"
    "post_attribution" -> "used your post"
    "milestone_post" -> if (item.milestone > 0) "${item.milestone} posts!" else "milestone"
    "poll_ended" -> "your poll ended"
    "post_flagged" -> "your post was flagged"
    "what_you_missed" -> "you missed this"
    else -> item.type.replace('_', ' ').ifBlank { "activity" }
}

@Composable
private fun ActivityRow(
    item: ActivityItem,
    accent: Color,
    opening: Boolean,
    onClick: () -> Unit,
) {
    val openBlog = LocalOpenBlog.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).clickable { onClick() },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = activityIcon(item.type),
                contentDescription = item.type,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.fromBlog.isNotBlank()) {
                    Text(
                        text = item.fromBlog,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable { openBlog(item.fromBlog) },
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = when {
                        opening -> "…"
                        else -> shortAge(item.timestamp)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.unread && AppCache.readActivity[item.id] != true) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(6.dp).background(accent, CircleShape))
                }
            }

            // The verb gets its own line, so a long blog name cannot squeeze it
            // into a two-word wrap.
            Text(
                text = activityText(item),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val extra = htmlToText(item.addedText ?: item.replyText ?: "")
            if (extra.isNotBlank()) {
                Text(
                    text = extra,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val summary = htmlToText(item.targetPostSummary).replace("\n", " ").take(80)
            if (summary.isNotBlank()) {
                Text(
                    text = "on: $summary",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (item.mediaUrl.isNotBlank()) {
            AsyncImage(
                model = item.mediaUrl,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

private fun shortAge(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return ""
    val now = Instant.now()
    val then = Instant.ofEpochSecond(timestampSeconds)
    val minutes = TimeUnit.SECONDS.toMinutes(now.epochSecond - then.epochSecond)
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 60 * 24 -> "${minutes / 60}h"
        minutes < 60 * 24 * 7 -> "${minutes / (60 * 24)}d"
        else -> then.atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    }
}
