package dev.venus.embr.ui

import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import dev.venus.embr.data.Notices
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
    /** Left edge and top edge of the card, in window pixels. */
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val rowHeightPx: Float,
    val headerPx: Float,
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
     * The hold-down variant. The geometry is worked out by the button in window
     * pixels and kept here, so the finger's position and the drawn rows agree
     * on which blog is under it.
     */
    fun pickerBlogs(): List<String> = AppCache.myBlogs.value.map { it.name }
        .ifEmpty { listOf(session.blogName) }
        .filter { it.isNotBlank() }

    fun beginReblogPicker(
        post: TumblrPost,
        leftPx: Float,
        topPx: Float,
        widthPx: Float,
        rowHeightPx: Float,
        headerPx: Float,
    ) {
        val blogs = pickerBlogs()
        if (blogs.isEmpty()) return
        picker = ReblogPicker(
            post = post,
            blogs = blogs,
            leftPx = leftPx,
            topPx = topPx,
            widthPx = widthPx,
            rowHeightPx = rowHeightPx,
            headerPx = headerPx,
        )
        pickerIndex = 0
    }

    var pickerIndex by mutableStateOf(0)
        private set

    /** Which row sits under [yPx], the finger's window position. */
    fun dragPickerTo(yPx: Float) {
        val picker = picker ?: return
        val index = ((yPx - picker.topPx - picker.headerPx) / picker.rowHeightPx).toInt()
        pickerIndex = index.coerceIn(0, picker.blogs.lastIndex)
    }

    fun pointerInsidePicker(yPx: Float): Boolean {
        val picker = picker ?: return false
        val bottom = picker.topPx + picker.headerPx + picker.rowHeightPx * picker.blogs.size
        return yPx in picker.topPx..bottom
    }

    /** Lifting the finger: send to the highlighted blog. */
    fun commitPicker(yPx: Float) {
        val picker = picker ?: return
        if (!pointerInsidePicker(yPx)) {
            cancelPicker()
            return
        }
        val blog = picker.blogs[pickerIndex]
        this.picker = null
        sendReblog(post = picker.post, comment = "", blog = blog)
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
                Notices.show("Reblogged to ${blog.ifBlank { session.blogName }}")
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
                    text = "Tumblr has no comment API, so this becomes the caption of your reblog. " +
                        "Leave it empty to reblog without one.",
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
 * The reblog button. A tap opens the comment dialog. Holding it opens a small
 * list of your blogs, and the same gesture keeps ownership of the finger, so
 * sliding onto a row and lifting sends the reblog there.
 */
@Composable
fun ReblogButton(
    actions: PostActions,
    post: TumblrPost,
    tint: Color,
    iconSize: Dp = 20.dp,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    var lastPointerY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val config = LocalConfiguration.current

    Box(
        modifier = Modifier
            .size(48.dp)
            .onGloballyPositioned { coords ->
                origin = coords.localToWindow(Offset.Zero)
                sizePx = coords.size
            }
            .pointerInput(post) {
                val rowPx = with(density) { 44.dp.toPx() }
                val headerPx = with(density) { 30.dp.toPx() }
                val cardWidthPx = with(density) { 176.dp.toPx() }
                val marginPx = with(density) { 8.dp.toPx() }
                val screenWidthPx = with(density) { config.screenWidthDp.dp.toPx() }
                val longPressMs = viewConfiguration.longPressTimeoutMillis
                val touchSlop = viewConfiguration.touchSlop

                fun openAt(local: Offset) {
                    val blogs = actions.pickerBlogs()
                    if (blogs.isEmpty()) return
                    // Row zero sits under the finger, with the header just above
                    // it, so a release without moving already picks the first blog.
                    val top = (origin.y - headerPx).coerceAtLeast(marginPx)
                    val left = (origin.x + sizePx.width / 2f - cardWidthPx / 2f)
                        .coerceIn(marginPx, screenWidthPx - cardWidthPx - marginPx)
                    actions.beginReblogPicker(
                        post = post,
                        leftPx = left,
                        topPx = top,
                        widthPx = cardWidthPx,
                        rowHeightPx = rowPx,
                        headerPx = headerPx,
                    )
                    lastPointerY = origin.y + local.y
                    actions.dragPickerTo(lastPointerY)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragged = false
                    val liftedEarly = withTimeoutOrNull(longPressMs) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (change.changedToUp()) return@withTimeoutOrNull true
                            if ((change.position - down.position).getDistance() > touchSlop) {
                                dragged = true
                                return@withTimeoutOrNull false
                            }
                        }
                        false
                    }

                    if (liftedEarly == true && !dragged) {
                        // A short tap: the comment dialog.
                        actions.beginReblog(post)
                        return@awaitEachGesture
                    }
                    if (dragged) return@awaitEachGesture

                    // The finger stayed put for the long-press window.
                    openAt(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        lastPointerY = origin.y + change.position.y
                        actions.dragPickerTo(lastPointerY)
                        change.consume()
                        if (change.changedToUp()) {
                            actions.commitPicker(lastPointerY)
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Repeat,
            contentDescription = "Reblog. Hold to pick a blog.",
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * The blog picker. It draws where the button said it should be, highlights the
 * row under the finger, and also accepts a direct tap, since a hold that never
 * moves can still be finished with a tap on the row.
 */
@Composable
private fun ReblogPickerOverlay(actions: PostActions) {
    val picker = actions.picker ?: return
    val rowHeight = with(LocalDensity.current) { picker.rowHeightPx.toDp() }
    val cardWidth = with(LocalDensity.current) { picker.widthPx.toDp() }

    Dialog(
        onDismissRequest = { actions.cancelPicker() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize()) {
            // The up can be delivered to this window instead of the button's,
            // depending on how the system routed the touch stream, so the
            // overlay also finishes the gesture from its own event.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(picker) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: continue
                                if (change.changedToUp()) {
                                    actions.dragPickerTo(change.position.y)
                                    actions.commitPicker(change.position.y)
                                    break
                                }
                            }
                        }
                    },
            )

            // The scrim only closes the picker; the gesture that opened it is
            // still owned by the button.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { actions.cancelPicker() },
            )

            Card(
                modifier = Modifier
                    .offset { IntOffset(picker.leftPx.roundToInt(), picker.topPx.roundToInt()) }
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
                                    if (index == actions.pickerIndex) {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable { actions.sendPick(picker.post, blog) }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = blog,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (index == actions.pickerIndex) {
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
