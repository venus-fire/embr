package dev.venus.ember.ui

import android.text.Html
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.venus.ember.data.BlogInfo
import dev.venus.ember.data.TumblrApi
import dev.venus.ember.data.TumblrPost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private sealed interface FeedState {
    data object Loading : FeedState
    data class Ready(val blog: BlogInfo?, val posts: List<TumblrPost>, val total: Int) : FeedState
    data class Failed(val message: String) : FeedState
}

@Composable
fun TimelineScreen(
    api: TumblrApi,
    blog: String,
    signedInAs: String = "",
    modifier: Modifier = Modifier,
) {
    var state by remember(blog) { mutableStateOf<FeedState>(FeedState.Loading) }
    var attempt by remember(blog) { mutableStateOf(0) }

    LaunchedEffect(blog, attempt) {
        state = FeedState.Loading
        state = try {
            val page = api.blogPosts(blog)
            FeedState.Ready(page.blog, page.posts, page.totalPosts)
        } catch (error: Exception) {
            FeedState.Failed(error.message ?: error::class.simpleName ?: "request failed")
        }
    }

    Box(modifier.fillMaxSize()) {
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
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { FeedHeader(current.blog, current.total, signedInAs) }
                items(current.posts, key = { it.idString.ifEmpty { it.id.toString() } }) { post ->
                    PostCard(post)
                }
            }
        }
    }
}

@Composable
private fun FeedHeader(blog: BlogInfo?, total: Int, signedInAs: String) {
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp)) {
        Text(
            text = blog?.title?.ifBlank { null } ?: blog?.name.orEmpty(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = buildString {
                // blog.url comes back as www.tumblr.com/blog/view/<name> on the v2
                // API, which is noise in a header. The canonical host is shorter.
                append(blog?.name?.takeIf { it.isNotBlank() }?.let { "$it.tumblr.com" }
                    ?: blog?.url?.removePrefix("https://")?.removePrefix("http://")?.removeSuffix("/")
                    ?: "")
                if (total > 0) append("   ·   $total posts")
                if (signedInAs.isNotBlank()) append("   ·   as $signedInAs")
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    }
}

@Composable
private fun PostCard(post: TumblrPost) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = buildString {
                    append(formatDate(post.timestamp))
                    if (post.type.isNotBlank() && post.type != "text") append("   ·   ${post.type}")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            post.title?.takeIf { it.isNotBlank() }?.let { title ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            post.photos.firstOrNull()?.let { photo ->
                val url = photo.urlAtLeast(640)
                if (url.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    AsyncImage(
                        model = url,
                        contentDescription = photo.caption.takeIf { it.isNotBlank() },
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        contentScale = ContentScale.Crop,
                    )
                }
            }

            val text = plainText(post)
            if (text.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (text.length > 700) text.take(700).trimEnd() + "…" else text,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            val footer = buildList {
                if (post.noteCount > 0) add("${post.noteCount} notes")
                if (post.tags.isNotEmpty()) add(post.tags.take(4).joinToString(" ") { "#$it" })
            }.joinToString("   ·   ")
            if (footer.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = footer,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun plainText(post: TumblrPost): String {
    val raw = post.body?.takeIf { it.isNotBlank() }
        ?: post.summary?.takeIf { it.isNotBlank() }
        ?: post.caption?.takeIf { it.isNotBlank() }
        ?: return ""
    return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()
}

private fun formatDate(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return ""
    val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    return Instant.ofEpochSecond(timestampSeconds).atZone(ZoneId.systemDefault()).format(formatter)
}
