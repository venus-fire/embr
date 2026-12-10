package dev.venus.embr.ui

import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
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
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.InteractionIndex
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
data class ReblogPicker(
    val post: TumblrPost,
    val blogs: List<String>,
    val anchorX: Float,
    val anchorY: Float,
)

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

    var picker by mutableStateOf<ReblogPicker?>(null)
        private set

    fun isLiked(post: TumblrPost): Boolean = InteractionIndex.isLiked(keyOf(post))

    fun toggleLike(post: TumblrPost) {
        val key = keyOf(post)
        val next = !InteractionIndex.isLiked(key)
        if (next && (post.id == 0L && post.idString.isBlank())) return
        InteractionIndex.markLiked(key, next)
        note = null
        scope.launch {
            runCatching {
                api.like(session, key, post.reblogKey, next)
            }.onFailure { failure ->
                // Put the heart back rather than leaving a lie on screen.
                InteractionIndex.markLiked(key, !next)
                note = failure.message ?: "could not reach Tumblr"
                Log.e("Embr", "like failed: ${failure::class.java.simpleName}: ${failure.message}")
            }
        }
    }

    fun beginReblog(post: TumblrPost) {
        reblogTarget = post
        note = null
    }

    /**
     * The hold-down variant: a small list of the account's blogs, chosen by
     * sliding onto one and releasing. Passing the finger over a row selects it,
     * and lifting sends the reblog to that blog.
     */
    fun beginReblogPicker(post: TumblrPost, anchorX: Float, anchorY: Float) {
        val blogs = AppCache.myBlogs.value.map { it.name }
            .ifEmpty { listOf(session.blogName) }
            .filter { it.isNotBlank() }
        if (blogs.isEmpty()) return
        picker = ReblogPicker(post = post, blogs = blogs, anchorX = anchorX, anchorY = anchorY)
    }

    fun cancelPicker() {
        if (!busy) picker = null
    }

    fun sendPick(post: TumblrPost, blog: String) {
        picker = null
        sendReblog(post = post, comment = "", blog = blog)
    }

    fun cancelReblog() {
        if (busy) return
        reblogTarget = null
    }

    fun sendReblog(post: TumblrPost, comment: String, blog: String = session.blogName) {
        if (busy) return
        busy = true
        note = null
        scope.launch {
            runCatching {
                api.reblog(
                    session = session,
                    blog = blog.ifBlank { session.blogName },
                    postId = keyOf(post),
                    reblogKey = post.reblogKey,
                    comment = comment.trim(),
                )
            }.onSuccess {
                busy = false
                reblogTarget = null
                note = null
                reblogDone = blog.ifBlank { session.blogName }
                InteractionIndex.markReblogged(keyOf(post), blog.ifBlank { session.blogName })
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
    ReblogPickerOverlay(actions)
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

/**
 * The reblog button. A tap opens the comment dialog; a hold opens the blog
 * picker, which is chosen by sliding and released on the blog you want.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReblogButton(
    actions: PostActions,
    post: TumblrPost,
    tint: Color,
    iconSize: Dp = 20.dp,
) {
    var anchorX by remember { mutableStateOf(0f) }
    var anchorY by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .size(48.dp)
            .onGloballyPositioned { coords ->
                val origin = coords.localToWindow(Offset.Zero)
                anchorX = origin.x + coords.size.width / 2f
                anchorY = origin.y
            }
            .combinedClickable(
                onClick = { actions.beginReblog(post) },
                onLongClick = { actions.beginReblogPicker(post, anchorX, anchorY) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Repeat,
            contentDescription = "Reblog. Hold to choose a blog.",
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * The blog picker itself. It is drawn in a full-screen dialog so the drag can
 * leave the card, and the row under the finger stays highlighted until release.
 */
@Composable
private fun ReblogPickerOverlay(actions: PostActions) {
    val picker = actions.picker ?: return
    val rowHeight = 44.dp
    val cardWidth = 176.dp
    val margin = 8.dp
    var selected by remember(picker) { mutableStateOf(0) }

    Dialog(
        onDismissRequest = { actions.cancelPicker() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f)),
        ) {
            val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
            val marginPx = with(LocalDensity.current) { margin.toPx() }
            val widthPx = with(LocalDensity.current) { cardWidth.toPx() }
            val maxWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val cardHeightPx = rowPx * picker.blogs.size

            val x = (picker.anchorX - widthPx / 2f).coerceIn(marginPx, maxWidthPx - widthPx - marginPx)
            // Above the finger when there is room, below it otherwise.
            val y = if (picker.anchorY - cardHeightPx - marginPx > 0f) {
                picker.anchorY - cardHeightPx - marginPx
            } else {
                picker.anchorY + marginPx
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(picker) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: continue
                                val position = change.position
                                val insideX = position.x in x..(x + widthPx)
                                val insideY = position.y in y..(y + cardHeightPx)
                                if (insideX && insideY) {
                                    val index = ((position.y - y) / rowPx).toInt()
                                        .coerceIn(0, picker.blogs.lastIndex)
                                    selected = index
                                }
                                if (change.changedToUp()) {
                                    if (insideX && insideY) {
                                        actions.sendPick(picker.post, picker.blogs[selected])
                                    } else {
                                        actions.cancelPicker()
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )

            Card(
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .width(cardWidth),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(
                        text = "Reblog to",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                    picker.blogs.forEachIndexed { index, blog ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .background(
                                    if (index == selected) {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = blog,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (index == selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
