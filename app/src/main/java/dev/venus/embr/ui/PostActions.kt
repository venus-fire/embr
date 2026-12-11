package dev.venus.embr.ui

import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import dev.venus.embr.data.postKeyOf
import dev.venus.embr.data.Notices
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Likes and reblogs, remembered for the life of the process. Tumblr's read
 * responses do not say whether you already liked a post, so the truth here is
 * local: it starts false and follows what this session did.
 */
/**
 * The picker is drawn as an overlay inside the app's own window, not in a
 * dialog. A dialog is a second window, and a gesture that started before it
 * existed keeps its events, so the release never arrived and the button stayed
 * stuck mid-gesture.
 */
object ReblogPickerHost {
    var actions: PostActions? by mutableStateOf(null)
        internal set
}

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

    fun isLiked(post: TumblrPost): Boolean = InteractionIndex.isLikedAnywhere(post)

    fun toggleLike(post: TumblrPost) {
        // Unliking acts on whichever post actually carries the like, so a filled
        // heart on a reblog clears the original instead of liking a second copy.
        val key = InteractionIndex.likedKeyOf(post) ?: keyOf(post)
        val next = InteractionIndex.liked[key] != true
        if (next && (post.id == 0L && post.idString.isBlank())) return
        InteractionIndex.markLiked(key, next)
        note = null
        scope.launch {
            runCatching {
                // The reblog key belongs to this post. When the like sits on the
                // trail root, it is not ours to send, so unlike goes by id alone.
                val reblogKey = if (key == keyOf(post)) post.reblogKey else ""
                api.like(session, key, reblogKey, next)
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
        ReblogPickerHost.actions = this
    }

    var pickerIndex by mutableStateOf(0)
        private set

    /** Where the button that opened the picker sits, for the confirmation. */
    var anchorX by mutableStateOf(0f)
        private set
    var anchorY by mutableStateOf(0f)
        private set

    fun setAnchor(x: Float, y: Float) {
        anchorX = x
        anchorY = y
    }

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
        if (ReblogPickerHost.actions === this) ReblogPickerHost.actions = null
        sendReblog(post = picker.post, comment = "", blog = blog)
    }

    fun cancelPicker() {
        if (!busy) {
            picker = null
            if (ReblogPickerHost.actions === this) ReblogPickerHost.actions = null
        }
    }

    fun sendPick(post: TumblrPost, blog: String) {
        picker = null
        if (ReblogPickerHost.actions === this) ReblogPickerHost.actions = null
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
                // The destination blog now has a new post at the top; tell any
                // timeline showing it to fetch again.
                AppCache.bump(blog.ifBlank { session.blogName })
                Notices.show(
                    text = "Reblogged to ${blog.ifBlank { session.blogName }}",
                    x = anchorX,
                    y = anchorY,
                )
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
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ReblogDialog(actions: PostActions) {
    val target = actions.reblogTarget ?: return
    var comment by remember(target) { mutableStateOf("") }
    var confirmDiscard by remember(target) { mutableStateOf(false) }

    fun requestClose() {
        if (actions.busy) return
        if (comment.isNotBlank()) confirmDiscard = true else actions.cancelReblog()
    }

    // Full screen and undismissable by accident: no outside tap, no back gesture.
    BackHandler(enabled = true) { requestClose() }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                modifier = Modifier.imePadding(),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    androidx.compose.material3.TopAppBar(
                        title = {
                            Text(
                                text = if (target.blogName.isBlank()) {
                                    "Reblog"
                                } else {
                                    "Reblog ${target.blogName}"
                                },
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { requestClose() }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close",
                                )
                            }
                        },
                        actions = {
                            if (actions.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.height(20.dp).padding(end = 12.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                TextButton(onClick = { actions.sendReblog(target, comment) }) {
                                    Text(if (comment.isBlank()) "Reblog" else "Reblog with comment")
                                }
                            }
                        },
                        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                    )
                },
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Reblogging ${target.blogName.ifBlank { "this post" }}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("Add a comment") },
                        placeholder = { Text("This becomes your caption") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 8,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Tumblr has no comment API, so this becomes the caption of your " +
                            "reblog. Leave it empty to reblog without one.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val note = actions.note
                    if (note != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this reblog?") },
            text = { Text("The comment has not been sent.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        actions.cancelReblog()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep writing") }
            },
        )
    }
}

/**
 * The reblog button. A tap opens the comment dialog; holding it opens the blog
 * list under the finger and keeps the gesture until the finger lifts, so the
 * release decides the blog. It also shows when the post is already reblogged.
 */
@Composable
fun ReblogButton(
    actions: PostActions,
    post: TumblrPost,
    tint: Color,
    iconSize: Dp = 34.dp,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    var lastPointerY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val alreadyReblogged = InteractionIndex.reblogDestination(postKeyOf(post)) != null

    Box(
        modifier = Modifier
            .size(48.dp)
            .onGloballyPositioned { coords ->
                origin = coords.localToWindow(Offset.Zero)
                sizePx = coords.size
            }
            .clickable { actions.beginReblog(post) }
            .pointerInput(post.id, post.idString) {
                val rowPx = with(density) { 44.dp.toPx() }
                val headerPx = with(density) { 30.dp.toPx() }
                val cardWidthPx = with(density) { 176.dp.toPx() }
                val marginPx = with(density) { 8.dp.toPx() }
                val screenWidthPx = with(density) { config.screenWidthDp.dp.toPx() }

                fun openAt(local: Offset) {
                    val blogs = actions.pickerBlogs()
                    if (blogs.isEmpty()) return
                    // The header sits above the touch point and row zero starts
                    // exactly there, so the first blog is under the finger.
                    val touchY = origin.y + local.y
                    // Row zero is centred on the finger and the header sits above
                    // it, with the card's own 4 dp inner padding taken off.
                    val top = (touchY - headerPx - rowPx / 2f - 4f)
                        .coerceAtLeast(marginPx)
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
                    actions.setAnchor(
                        origin.x + sizePx.width / 2f,
                        origin.y + sizePx.height + 6f,
                    )
                    lastPointerY = touchY
                    actions.dragPickerTo(lastPointerY)
                }

                // This detector owns the whole hold: it reports the start, every
                // drag, and the lift, so the release decides the blog.
                detectDragGesturesAfterLongPress(
                    onDragStart = { local -> openAt(local) },
                    onDrag = { change, _ ->
                        lastPointerY = origin.y + change.position.y
                        actions.dragPickerTo(lastPointerY)
                        change.consume()
                    },
                    onDragEnd = {
                        if (actions.picker != null) actions.commitPicker(lastPointerY)
                    },
                    onDragCancel = { actions.cancelPicker() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Repeat,
            contentDescription = if (alreadyReblogged) {
                "Reblogged to ${InteractionIndex.reblogDestination(postKeyOf(post))}"
            } else {
                "Reblog. Hold to pick a blog."
            },
            tint = if (alreadyReblogged) MaterialTheme.colorScheme.primary else tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * The blog picker, drawn inside the app window above everything else. It reads
 * its position from the button and never takes the gesture away from it.
 */
@Composable
fun ReblogPickerOverlay() {
    val actions = ReblogPickerHost.actions ?: return
    val picker = actions.picker ?: return
    val rowHeight = with(LocalDensity.current) { picker.rowHeightPx.toDp() }
    val cardWidth = with(LocalDensity.current) { picker.widthPx.toDp() }

    // The picker's numbers are window coordinates, so the container's own window
    // origin has to come back off them. Without this, being nested inside any
    // padded layout (status bar, navigation bar) draws the card that far down the
    // screen, which is why the header sat under the finger.
    var containerOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                containerOrigin = coordinates.localToWindow(androidx.compose.ui.geometry.Offset.Zero)
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f)),
        )
        val visible = remember(picker) { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(
            visibleState = visible,
            enter = scaleIn(initialScale = 0.9f, animationSpec = tween(150)) +
                fadeIn(animationSpec = tween(120)),
            exit = scaleOut(targetScale = 0.95f) + fadeOut(),
            modifier = Modifier
                .offset {
                    IntOffset(
                        (picker.leftPx - containerOrigin.x).roundToInt(),
                        (picker.topPx - containerOrigin.y).roundToInt(),
                    )
                },
        ) {
        Card(
            modifier = Modifier.width(cardWidth),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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

        // Topmost layer: the release decides. A lift inside the card sends to the
        // row under the finger, a lift anywhere else cancels. It sits above the
        // rows, so a tap and a drag-release are the same code path.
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
    }
}
