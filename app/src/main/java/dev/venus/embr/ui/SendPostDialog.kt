package dev.venus.embr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.MessagesApi
import dev.venus.embr.data.Notices
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sends a post into a direct message conversation.
 *
 * The recipient has to be a blog that can be messaged, so the list is the blogs
 * this account follows. Tumblr's own client calls `/v2/chats/bulkshare/post` with
 * the post and a list of conversation participants, which is what this does.
 */
@Composable
fun SendPostDialog(
    api: TumblrApi,
    session: Session,
    post: TumblrPost,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var blogs by remember { mutableStateOf(AppCache.following.value.map { it.name }) }
    var loading by remember { mutableStateOf(blogs.isEmpty()) }
    var query by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        // Tumblr caps a following page at 20, so the list is paged in until it
        // stops producing new blogs. Showing only the first page looked like a
        // short list of follows rather than a short fetch.
        val seen = LinkedHashSet<String>(blogs)
        var offset = 0
        var finished = false
        while (offset < 400 && !finished) {
            val result = runCatching { api.following(session, limit = 20, offset = offset) }
            val page = result.getOrNull()
            if (page == null) {
                if (seen.isEmpty()) failure = result.exceptionOrNull()?.message
                finished = true
            } else {
                val fresh = page.blogs.map { it.name }.filter { seen.add(it) }
                if (fresh.isEmpty()) finished = true else offset += page.blogs.size
            }
        }
        blogs = seen.toList()
        loading = false
    }

    val shown = blogs.filter { query.isBlank() || it.contains(query, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = { if (sending == null) onClose() },
        title = { Text("Send to a conversation") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Blog") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (failure != null) {
                    Text(
                        text = failure.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                when {
                    loading -> Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.padding(8.dp))
                        Text("Loading the blogs you follow")
                    }

                    shown.isEmpty() -> Text(
                        text = "No blog matches that.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )

                    else -> LazyColumn(Modifier.heightIn(max = 280.dp).padding(top = 8.dp)) {
                        items(shown) { blog ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = sending == null) {
                                        sending = blog
                                        failure = null
                                        scope.launch {
                                            val result = runCatching {
                                                withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    MessagesApi.ensureToken(context, session.blogName)
                                                        ?: throw IllegalStateException("No messenger session")
                                                }
                                                MessagesApi.sendPost(
                                                    blog = session.blogName,
                                                    participant = blog,
                                                    postId = post.idString.ifEmpty { post.id.toString() },
                                                    postBlog = post.blogName,
                                                )
                                            }
                                            sending = null
                                            result.onSuccess {
                                                Notices.show("Sent to $blog")
                                                onClose()
                                            }.onFailure {
                                                val text = it.message.orEmpty()
                                                failure = if (text.contains("stale") || text.contains("401")) {
                                                    "Tumblr will not accept a send from a third-party app. " +
                                                        "Send it from the conversation in Messages instead."
                                                } else {
                                                    text.ifBlank { "Tumblr would not send it" }
                                                }
                                            }
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(
                                    text = blog,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f),
                                )
                                if (sending == blog) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.padding(start = 8.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onClose, enabled = sending == null) { Text("Cancel") }
        },
    )
}
