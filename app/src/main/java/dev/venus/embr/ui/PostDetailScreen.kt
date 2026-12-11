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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.NotesMemory
import dev.venus.embr.data.Notices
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
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PostDetailScreen(
    post: TumblrPost,
    colors: BlogColors?,
    actions: PostActions? = null,
    api: TumblrApi,
    session: Session,
    onBack: () -> Unit,
    onDeleted: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val accent = colors?.accent ?: MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val isMine = post.blogName.equals(session.blogName, ignoreCase = true)
    var showEdit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteBusy by remember { mutableStateOf(false) }
    val openBlog = LocalOpenBlog.current

    var notes by remember(post.idString) { mutableStateOf<List<Note>>(emptyList()) }
    var totalNotes by remember(post.idString) { mutableStateOf(post.noteCount) }
    var nextBefore by remember(post.idString) { mutableStateOf<Long?>(null) }
    var notesState by remember(post.idString) { mutableStateOf<NotesState>(NotesState.Loading) }
    var loadingMore by remember(post.idString) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var showWeb by remember { mutableStateOf(false) }
    var showSend by remember { mutableStateOf(false) }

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
            // Same buffer as the feeds: a short correction upward should not bring
            // this bar back.
            if (moved < -48 || index == 0 && offset < 24) barVisible = true
            lastIndex = index
            lastOffset = offset
        }
    }

    val cacheKey = AppCache.noteKey(post.blogName, post.idString)

    fun remember() {
        AppCache.notes[cacheKey] = NotesMemory(notes, totalNotes, nextBefore)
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
        remember()
    }

    LaunchedEffect(post.idString) {
        // A post already read this session opens on its cached notes and does not
        // ask Tumblr again for the first page.
        val cached = AppCache.notes[cacheKey]
        if (cached != null) {
            notes = cached.notes
            totalNotes = cached.total
            nextBefore = cached.nextBefore
            notesState = NotesState.Ready
            return@LaunchedEffect
        }
        notesState = try {
            loadPage(null)
            NotesState.Ready
        } catch (failure: Exception) {
     failure.rethrowIfCancelled()
            NotesState.Failed(failure.message ?: "could not load notes")
        }
    }

    // Infinite scroll through the notes: the button stays as a fallback for the
    // case where the list is too short to trigger this.
    LaunchedEffect(listState, notes.size, nextBefore) {
        snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) to info.totalItemsCount
        }
            .collect { (last, total) ->
                val hasMore = nextBefore != null
                // The header rows sit in the same list, so the trigger comes off
                // the total item count rather than the note count.
                if (hasMore && !loadingMore && notes.isNotEmpty() && last >= total - 3) {
                    loadingMore = true
                    try {
                        loadPage(nextBefore)
                    } catch (failure: Exception) {
                        // Leaving the screen cancels this load. That is not a
                        // failure, and reporting it as one put an error on the
                        // notes the next time the post was opened.
                        failure.rethrowIfCancelled()
                        notesState = NotesState.Failed(
                            failure.message ?: "could not load more notes",
                        )
                    }
                    loadingMore = false
                }
            }
    }

    var refreshingNotes by remember(post.idString) { mutableStateOf(false) }
    var notesReload by remember(post.idString) { mutableStateOf(0) }
    LaunchedEffect(post.idString, notesReload) {
        if (notesReload == 0) return@LaunchedEffect
        // A pull drops the cached page and asks again, so a post that gained notes
        // while it was open shows them.
        AppCache.notes.remove(cacheKey)
        notes = emptyList()
        nextBefore = null
        notesState = NotesState.Loading
        notesState = try {
            loadPage(null)
            NotesState.Ready
        } catch (failure: Exception) {
            failure.rethrowIfCancelled()
            NotesState.Failed(failure.message ?: "could not load notes")
        }
        refreshingNotes = false
    }

    Box(modifier.fillMaxSize()) {
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = refreshingNotes,
            onRefresh = { refreshingNotes = true; notesReload++ },
            modifier = Modifier.fillMaxSize(),
        ) {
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

            val images = postImages(post)
            if (images.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        images.forEachIndexed { index, image ->
                            InlineImage(image = image, images = images, index = index, post = post)
                        }
                    }
                }
            }

            val video = postVideo(post)
            if (video != null) {
                item {
                    Spacer(Modifier.height(14.dp))
                    InlineVideo(video = video)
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
                    items(notes.size) { index ->
                        // New pages of notes fade in and the rows below settle
                        // instead of appearing all at once.
                        Box(
                            Modifier.animateItem(
                                fadeInSpec = tween(180),
                                placementSpec = spring(stiffness = 380f),
                            ),
                        ) {
                            NoteRow(notes[index], accent, onOpenBlog = openBlog)
                        }
                    }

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
                                            try {
                                                loadPage(nextBefore)
                                            } catch (failure: Exception) {
                                                failure.rethrowIfCancelled()
                                                notesState = NotesState.Failed(
                                                    failure.message ?: "could not load more notes",
                                                )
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
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = post.blogName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable { openBlog(post.blogName) },
                        )
                        // The avatar sits on the right of the name, the way it does
                        // on the cards in the feeds.
                        if (post.blogName.isNotBlank()) {
                            Box(Modifier.padding(start = 8.dp)) {
                                BlogAvatar(blog = post.blogName, size = 34.dp)
                            }
                        }
                    }
                    FollowButton(
                        api = api,
                        session = session,
                        blog = post.blogName,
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
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        ReblogButton(
                            actions = actions,
                            post = post,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            iconSize = 34.dp,
                        )
                    }
                    if (isMine) {
                        IconButton(onClick = { showEdit = true }) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit this post",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete this post",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (post.postUrl.isNotBlank()) {
                        Hint(tip = "Send this post in a message") {
                        IconButton(onClick = { showSend = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send this post in a message",
                                tint = accent,
                            )
                        }
                        }
                        Hint(tip = "Open this post on Tumblr inside the app") {
                        IconButton(onClick = { showWeb = true }) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = "Open this post on Tumblr inside the app",
                                tint = accent,
                            )
                        }
                        }
                        Hint(tip = "Open in your browser") {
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
        }

    if (showWeb) {
        PostWebView(url = post.postUrl, onClose = { showWeb = false })
    }

    if (showSend && actions != null) {
        SendPostDialog(
            api = api,
            session = session,
            post = post,
            onClose = { showSend = false },
        )
    }

    if (showEdit) {
        EditPostDialog(
            post = post,
            onDismiss = { showEdit = false },
            onSave = { title, body, tags ->
                scope.launch {
                    runCatching {
                        api.editPost(
                            session = session,
                            blog = post.blogName,
                            postId = post.idString.ifEmpty { post.id.toString() },
                            type = post.type.ifBlank { "text" },
                            fields = buildMap {
                                if (title.isNotBlank()) put("title", title)
                                put("body", body)
                                if (tags.isNotBlank()) put("tags", tags)
                            },
                        )
                    }.onSuccess {
                        showEdit = false
                        onBack()
                    }.onFailure {
                        Notices.show(it.message ?: "the edit did not go through")
                    }
                }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleteBusy) confirmDelete = false },
            title = { Text("Delete this post?") },
            text = { Text("It is removed from your blog. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteBusy = true
                        scope.launch {
                            runCatching {
                                api.deletePost(
                                    session = session,
                                    blog = post.blogName,
                                    postId = post.idString.ifEmpty { post.id.toString() },
                                )
                            }.onSuccess {
                                deleteBusy = false
                                confirmDelete = false
                                Notices.show("Post deleted")
                                onDeleted(post.idString.ifEmpty { post.id.toString() })
                                onBack()
                            }.onFailure {
                                deleteBusy = false
                                confirmDelete = false
                                Notices.show(it.message ?: "the delete did not go through")
                            }
                        }
                    },
                ) { Text(if (deleteBusy) "Deleting" else "Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Keep it") }
            },
        )
    }
}

/** Editing a post the account owns. Text posts get a title and a body; anything
 *  else edits its caption, which is what the API accepts for those types. */
@Composable
private fun EditPostDialog(
    post: TumblrPost,
    onDismiss: () -> Unit,
    onSave: (title: String, body: String, tags: String) -> Unit,
) {
    var title by remember { mutableStateOf(post.title.orEmpty()) }
    var body by remember { mutableStateOf(textBlocks(post).joinToString("\n\n")) }
    var tags by remember { mutableStateOf(post.tags.joinToString(",")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit this post") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (post.type == "text") {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Text") },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags, separated by commas") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, body, tags) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
