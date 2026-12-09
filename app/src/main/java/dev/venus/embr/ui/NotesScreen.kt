package dev.venus.embr.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.Note
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Notes on her own recent posts.
 *
 * The v2 API has no account-wide notes endpoint, so this is assembled the only
 * honest way available: take her last few posts that carry notes at all, ask
 * each one for its newest notes, and merge the results into one timeline. It is
 * a handful of requests rather than one, which is why the post count is small.
 */
@Composable
fun NotesScreen(
    api: TumblrApi,
    session: Session,
    modifier: Modifier = Modifier,
) {
    val blog = session.blogName.ifBlank { "" }
    val cache = remember(api) { BlogColourCache(api) }
    var entries by remember(blog) { mutableStateOf<List<NoteEntry>>(emptyList()) }
    var loading by remember(blog) { mutableStateOf(true) }
    var error by remember(blog) { mutableStateOf<String?>(null) }
    var attempt by remember(blog) { mutableStateOf(0) }
    var openPost by remember(blog) { mutableStateOf<TumblrPost?>(null) }
    val detailHost = LocalDetailHost.current
    LaunchedEffect(openPost) { detailHost.isOpen = openPost != null }

    LaunchedEffect(blog, attempt) {
        loading = true
        error = null
        entries = emptyList()
        if (blog.isBlank()) {
            error = "No blog name on this account."
            loading = false
            return@LaunchedEffect
        }
        try {
            val posts = api.blogPosts(blog, limit = 20, session = session).posts
                .filter { it.noteCount > 0 }
                .take(5)
            val collected = buildList {
                posts.forEach { post ->
                    val page = runCatching { api.notes(blog, post.idString, session, limit = 10) }.getOrNull()
                    page?.notes?.forEach { add(NoteEntry(post, it)) }
                }
            }
            entries = collected.sortedByDescending { it.note.timestamp }
            cache.load(entries.map { it.note.blogName }.distinct(), session)
        } catch (failure: Exception) {
            error = failure.message ?: "could not load notes"
        }
        loading = false
    }

    Box(modifier.fillMaxSize()) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            entries.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No notes yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error ?: "Your recent posts have no notes on them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { attempt++ }) { Text("Try again") }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Text(
                            text = "Notes",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "${entries.size} recent notes across your last posts",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }

                items(entries.size) { index ->
                    val entry = entries[index]
                    NotesRow(
                        entry = entry,
                        accent = coloursFor(
                            blog = entry.note.blogName,
                            theme = cache.themeOf(entry.note.blogName),
                            base = MaterialTheme.colorScheme.background,
                        ).accent,
                        onClick = { openPost = entry.post },
                    )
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
                        colours = coloursFor(
                            blog = shown.blogName,
                            theme = cache.themeOf(shown.blogName),
                            base = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                        api = api,
                        session = session,
                        onBack = { openPost = null },
                    )
                }
            }
        }
    }
}

private data class NoteEntry(val post: TumblrPost, val note: Note)

private fun iconFor(type: String): ImageVector = when (type) {
    "like" -> Icons.Filled.Favorite
    "reblog" -> Icons.Filled.Repeat
    "follow" -> Icons.Filled.PersonAdd
    "answer", "reply" -> Icons.Filled.QuestionAnswer
    else -> Icons.Filled.Info
}

@Composable
private fun NotesRow(entry: NoteEntry, accent: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val openBlog = LocalOpenBlog.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clickable { onClick() },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = iconFor(entry.note.type),
            contentDescription = entry.note.type,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.note.blogName.ifBlank { "someone" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { openBlog(entry.note.blogName) },
            )
            val extra = htmlToText(entry.note.addedText ?: entry.note.replyText ?: entry.note.answer ?: "")
            if (extra.isNotBlank()) {
                Text(
                    text = extra,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val excerpt = htmlToText(entry.post.summary ?: entry.post.body ?: "")
                .replace("\n", " ")
                .take(70)
            if (excerpt.isNotBlank()) {
                Text(
                    text = "on: $excerpt",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = relativeDate(entry.note.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun relativeDate(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return ""
    val then = Instant.ofEpochSecond(timestampSeconds)
    val formatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    return then.atZone(ZoneId.systemDefault()).format(formatter)
}
