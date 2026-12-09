package dev.venus.embr.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.AsyncImage
import dev.venus.embr.data.Note
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One post, full text, and its notes.
 *
 * The feed card cuts bodies at 700 characters and shows only the root and
 * newest generation of a reblog; this screen is where the whole chain lives.
 * Notes are read-only here. Liking and reblogging write to the account, so they
 * are a separate step rather than something this screen does quietly.
 *
 * Navigation lives in a bar pinned to the bottom that retreats as the list
 * scrolls down and returns as it scrolls up, so the top of the screen is always
 * content.
 */
@Composable
fun PostDetailScreen(
    post: TumblrPost,
    colors: BlogColors?,
    actions: PostActions? = null,
    api: TumblrApi,
    session: Session,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val accent = colors?.accent ?: MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val openBlog = LocalOpenBlog.current

    var notes by remember(post.idString) { mutableStateOf<List<Note>>(emptyList()) }
    var totalNotes by remember(post.idString) { mutableStateOf(post.noteCount) }
    var nextBefore by remember(post.idString) { mutableStateOf<Long?>(null) }
    var notesState by remember(post.idString) { mutableStateOf<NotesState>(NotesState.Loading) }
    var loadingMore by remember(post.idString) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val listState = rememberLazyListState()
    var barVisible by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var lastIndex = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            val moved = if (index != lastIndex) {
                (index - lastIndex) * 400
            } else {
                offset - lastOffset
            }
            // Small movements are finger noise; only a real drag moves the bar.
            if (moved > 12) barVisible = false
            if (moved < -12 || index == 0 && offset < 24) barVisible = true
            lastIndex = index
            lastOffset = offset
        }
    }

    suspend fun loadPage(before: Long?) {
        val page = api.notes(
            blog = post.blogName,
            postId = post.idString,
            session = session,
            before = before,
        )
        notes = if (before == null) page.notes else notes + page.notes
        totalNotes = page.totalNotes
        nextBefore = page.nextBefore
    }

    LaunchedEffect(post.idString) {
        notesState = try {
            loadPage(null)
            NotesState.Ready
        } catch (failure: Exception) {
            NotesState.Failed(failure.message ?: "could not load notes")
        }
    }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        ) {
            item {
                Text(
                    text = post.blogName,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { openBlog(post.blogName) },
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(formatDate(post.timestamp))
                        if (post.type.isNotBlank() && post.type != "text") append("   ·   ${post.type}")
                        if (totalNotes > 0) append("   ·   $totalNotes notes")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = accent)
            }

            post.title?.takeIf { it.isNotBlank() }?.let { title ->
                item {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            val trailImages = imagesInHtml(post)
            if (post.playableVideoUrl.isNotBlank()) {
                item {
                    Spacer(Modifier.height(14.dp))
                    InlineMedia(
                        url = post.playableVideoUrl,
                        isVideo = true,
                        thumbnailUrl = post.thumbnailUrl,
                        width = post.video?.width ?: post.thumbnailWidth,
                        height = post.video?.height ?: post.thumbnailHeight,
                    )
                }
            }

            if (trailImages.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        trailImages.forEach { image ->
                            InlineMedia(
                                url = image.url,
                                width = image.width,
                                height = image.height,
                            )
                        }
                    }
                }
            }

            if (post.playableAudioUrl.isNotBlank()) {
                item {
                    Spacer(Modifier.height(14.dp))
                    AudioPostCard(
                        post = post,
                        accent = colors?.accent ?: MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (post.photos.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        post.photos.forEach { photo ->
                            val url = photo.urlAtLeast(720)
                            if (url.isNotBlank()) {
                                InlineMedia(
                                    url = photo.urlAtLeast(1280),
                                    width = photo.widthOf(photo.urlAtLeast(1280)),
                                    height = photo.heightOf(photo.urlAtLeast(1280)),
                                    contentDescription = photo.caption.takeIf { it.isNotBlank() },
                                )
                                val caption = htmlToText(photo.caption)
                                if (caption.isNotBlank()) {
                                    Text(
                                        text = caption,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val chain = fullChain(post)
            items(chain.size) { index ->
                val (author, text) = chain[index]
                Column {
                    Spacer(Modifier.height(16.dp))
                    if (author.isNotBlank()) {
                        Text(
                            text = author,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { openBlog(author) },
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            if (post.tags.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = post.tags.joinToString("  ") { "#$it" },
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                    )
                }
            }

            item {
                Spacer(Modifier.height(24.dp))
                HorizontalDivider(color = accent)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (totalNotes > 0) "Notes · $totalNotes" else "Notes",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
            }

            when (val state = notesState) {
                NotesState.Loading -> item {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = accent, modifier = Modifier.height(24.dp))
                    }
                }

                is NotesState.Failed -> item {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                NotesState.Ready -> {
                    items(notes.size) { index -> NoteRow(notes[index], accent, onOpenBlog = openBlog) }

                    when {
                        nextBefore != null -> item {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (loadingMore) {
                                    CircularProgressIndicator(color = accent, modifier = Modifier.height(22.dp))
                                } else {
                                    TextButton(onClick = {
                                        loadingMore = true
                                        scope.launch {
                                            runCatching { loadPage(nextBefore) }
                                                .onFailure {
                                                    notesState = NotesState.Failed(it.message ?: "could not load more notes")
                                                }
                                            loadingMore = false
                                        }
                                    }) { Text("Load more notes") }
                                }
                            }
                        }

                        notes.isEmpty() -> item {
                            Text(
                                text = "No notes yet.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = barVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        ) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = accent,
                        )
                    }
                    Text(
                        text = post.blogName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).clickable { openBlog(post.blogName) },
                    )
                    if (actions != null) {
                        IconButton(onClick = { actions.toggleLike(post) }) {
                            Icon(
                                imageVector = if (actions.isLiked(post)) {
                                    Icons.Filled.Favorite
                                } else {
                                    Icons.Filled.FavoriteBorder
                                },
                                contentDescription = "Like",
                                tint = if (actions.isLiked(post)) {
                                    accent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        ReblogButton(
                            actions = actions,
                            post = post,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            iconSize = 24.dp,
                        )
                    }
                    if (post.postUrl.isNotBlank()) {
                        IconButton(onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, post.postUrl.toUri())
                            runCatching { context.startActivity(intent) }
                        }) {
                            Icon(
                                imageVector = Icons.Filled.OpenInNew,
                                contentDescription = "Open on Tumblr",
                                tint = accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface NotesState {
    data object Loading : NotesState
    data object Ready : NotesState
    data class Failed(val message: String) : NotesState
}

/** The icon that says what kind of note this is, at a glance. */
private fun noteIcon(type: String): ImageVector = when (type) {
    "like" -> Icons.Filled.Favorite
    "reblog" -> Icons.Filled.Repeat
    "reply" -> Icons.Filled.ChatBubble
    "follow" -> Icons.Filled.PersonAdd
    "posted" -> Icons.Filled.Add
    "answer" -> Icons.Filled.QuestionAnswer
    else -> Icons.Filled.Info
}

@Composable
private fun NoteRow(note: Note, accent: Color, onOpenBlog: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = noteIcon(note.type),
            contentDescription = note.type,
            tint = accent,
            modifier = Modifier.width(20.dp).height(20.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = note.blogName.ifBlank { "someone" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { onOpenBlog(note.blogName) },
            )
            val extra = htmlToText(note.addedText ?: note.replyText ?: note.answer ?: "")
            if (extra.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = extra,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = shortDate(note.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun shortDate(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return ""
    val formatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    return Instant.ofEpochSecond(timestampSeconds).atZone(ZoneId.systemDefault()).format(formatter)
}
