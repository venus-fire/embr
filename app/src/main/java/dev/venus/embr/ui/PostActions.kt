package dev.venus.embr.ui

import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Likes and reblogs, remembered for the life of the process. Tumblr's read
 * responses do not say whether you already liked a post, so the truth here is
 * local: it starts false and follows what this session did.
 */
private object LikedPosts {
    val liked = mutableStateMapOf<String, Boolean>()
}

private fun keyOf(post: TumblrPost): String =
    post.idString.ifBlank { post.id.toString() }

/**
 * The write actions a feed needs, plus the reblog dialog that goes with them.
 * Every feed builds one of these and hands the same object to its cards, so a
 * like in the dashboard is reflected in My blog too.
 */
class PostActions internal constructor(
    private val api: TumblrApi,
    private val session: Session,
    private val scope: CoroutineScope,
) {
    var reblogTarget by mutableStateOf<TumblrPost?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var note by mutableStateOf<String?>(null)
        private set

    fun isLiked(post: TumblrPost): Boolean = LikedPosts.liked[keyOf(post)] == true

    fun toggleLike(post: TumblrPost) {
        val key = keyOf(post)
        val next = LikedPosts.liked[key] != true
        if (next && (post.id == 0L && post.idString.isBlank())) return
        LikedPosts.liked[key] = next
        note = null
        scope.launch {
            runCatching {
                api.like(session, key, post.reblogKey, next)
            }.onFailure { failure ->
                // Put the heart back rather than leaving a lie on screen.
                LikedPosts.liked[key] = !next
                note = failure.message ?: "could not reach Tumblr"
                Log.e("Embr", "like failed: ${failure::class.java.simpleName}: ${failure.message}")
            }
        }
    }

    fun beginReblog(post: TumblrPost) {
        reblogTarget = post
        note = null
    }

    fun cancelReblog() {
        if (busy) return
        reblogTarget = null
    }

    fun sendReblog(post: TumblrPost, comment: String) {
        if (busy) return
        busy = true
        note = null
        scope.launch {
            runCatching {
                api.reblog(
                    session = session,
                    blog = session.blogName,
                    postId = keyOf(post),
                    reblogKey = post.reblogKey,
                    comment = comment.trim(),
                )
            }.onSuccess {
                busy = false
                reblogTarget = null
                note = null
                reblogDone = post.blogName
            }.onFailure { failure ->
                busy = false
                note = failure.message ?: "could not reach Tumblr"
                Log.e("Embr", "reblog failed: ${failure::class.java.simpleName}: ${failure.message}")
            }
        }
    }

    /** Set to the blog a reblog just went to, so a screen can say so once. */
    var reblogDone by mutableStateOf<String?>(null)
}

@Composable
fun rememberPostActions(api: TumblrApi, session: Session): PostActions {
    val scope = rememberCoroutineScope()
    val actions = remember(api, session.token) { PostActions(api, session, scope) }
    ReblogDialog(actions)
    return actions
}

/**
 * The reblog sheet. There is no comment endpoint in the public API, so the box
 * takes a caption for the reblog; on Tumblr that is what commenting on someone
 * else's post means in practice.
 */
@Composable
private fun ReblogDialog(actions: PostActions) {
    val target = actions.reblogTarget ?: return
    var comment by remember(target) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { actions.cancelReblog() },
        title = { Text("Reblog ${target.blogName.ifBlank { "this post" }}") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Add a comment") },
                    placeholder = { Text("This becomes your caption") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Tumblr's public API has no comment form of its own, so a comment " +
                        "here is the caption of your reblog. Typing nothing reblogs it as is.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val note = actions.note
                if (note != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            if (actions.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.height(20.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                TextButton(onClick = { actions.sendReblog(target, comment) }) {
                    Text(if (comment.isBlank()) "Reblog" else "Reblog with comment")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { actions.cancelReblog() }) { Text("Cancel") }
        },
    )
}
