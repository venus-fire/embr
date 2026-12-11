package dev.venus.embr.ui

import android.text.Html
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.venus.embr.data.AppSettings
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.venus.embr.data.InteractionIndex
import dev.venus.embr.data.TumblrPost
import dev.venus.embr.data.postKeyOf
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One post. Shared by the blog timeline and the dashboard so the two feeds
 * cannot drift apart.
 *
 * Colors come from the blog that posted it: [colors] carries an accent taken
 * from that blog's own theme and a solid card body mixed from it. The accent
 * runs down the left edge as a spine, which is what makes a scroll of the
 * dashboard readable at a glance.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PostCard(
    post: TumblrPost,
    showBlog: Boolean = false,
    colors: BlogColors? = null,
    liked: Boolean = false,
    onLike: (() -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    onReblog: (() -> Unit)? = null,
    onSend: (() -> Unit)? = null,
    actions: PostActions? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val accent = colors?.accent ?: MaterialTheme.colorScheme.primary
    val container = colors?.container ?: MaterialTheme.colorScheme.surfaceVariant

    val doubleTapWindowMs = LocalSettings.current?.doubleTapWindowMs
        ?: AppSettings.DEFAULT_DOUBLE_TAP_MS
    val tapScope = rememberCoroutineScope()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                when {
                    // A double tap likes the post, which is the gesture the
                    // official app uses, so single tap still opens it. The gap
                    // between the taps is ours, not the platform's 300 ms.
                    onDoubleTap != null -> Modifier.pointerInput(
                        onDoubleTap,
                        doubleTapWindowMs,
                    ) {
                        var firstTapAt = 0L
                        detectTapGestures(onTap = {
                            val now = android.os.SystemClock.uptimeMillis()
                            if (firstTapAt != 0L && now - firstTapAt <= doubleTapWindowMs) {
                                firstTapAt = 0L
                                onDoubleTap.invoke()
                            } else {
                                firstTapAt = now
                                // Opening waits for the window to pass, because
                                // until then this could still be a double tap.
                                tapScope.launch {
                                    delay(doubleTapWindowMs.toLong() + 16L)
                                    if (firstTapAt == now) {
                                        firstTapAt = 0L
                                        onClick?.invoke()
                                    }
                                }
                            }
                        })
                    }

                    onClick != null -> Modifier.clickable(onClick = onClick)
                    else -> Modifier
                }
            ),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = container,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accent),
            )
            Column(Modifier.padding(start = 12.dp, top = 14.dp, end = 14.dp, bottom = 14.dp)) {
                if (showBlog && post.blogName.isNotBlank()) {
                    val openBlog = LocalOpenBlog.current
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = post.blogName,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { openBlog(post.blogName) },
                        )
                        BlogAvatar(blog = post.blogName)
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // On her own blog the card is attributed to her, which hides the
                // fact that it is a reblog. Name the blog it came from instead.
                // A blocks-format reblog carries no trail, so the root author
                // comes from the reblogged_root_name field instead.
                val rootAuthor = post.trail
                    .firstOrNull { it.isRootItem }?.blog?.name
                    ?.takeIf { it.isNotBlank() }
                    ?: post.rebloggedRootName.takeIf { it.isNotBlank() }
                    ?: post.trail.firstOrNull()?.blog?.name?.takeIf { it.isNotBlank() }
                    ?: post.rebloggedFromName.takeIf { it.isNotBlank() }
                    ?: post.parentBlogName
                if (rootAuthor.isNotBlank() && !rootAuthor.equals(post.blogName, ignoreCase = true)) {
                    val openBlog = LocalOpenBlog.current
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "reblogged from $rootAuthor",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { openBlog(rootAuthor) },
                        )
                        // Her own timeline hides the leading blog name, so the
                        // picture sits with whoever the card is credited to.
                        if (!showBlog) BlogAvatar(blog = rootAuthor, size = 44.dp)
                    }
                    Spacer(Modifier.height(4.dp))
                }

                val reblogDestination = InteractionIndex.reblogDestination(postKeyOf(post))
                if (reblogDestination != null) {
                    Text(
                        text = "reblogged to $reblogDestination",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                    )
                    Spacer(Modifier.height(2.dp))
                }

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

                val images = remember(post.idString, post.id) { postImages(post) }
                images.forEachIndexed { index, image ->
                    Spacer(Modifier.height(10.dp))
                    InlineImage(
                        image = image,
                        images = images,
                        index = index,
                        post = post,
                        onDoubleTap = if (actions != null) {
                            { actions.toggleLike(post) }
                        } else {
                            null
                        },
                    )
                }

                val video = remember(post.idString, post.id) { postVideo(post) }
                if (video != null) {
                    Spacer(Modifier.height(10.dp))
                    InlineVideo(video = video, onOpenPost = onClick)
                }

                if (post.playableAudioUrl.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    AudioPostCard(post = post, accent = accent)
                }

                textBlocks(post).forEachIndexed { index, block ->
                    if (index > 0) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = accent)
                        Spacer(Modifier.height(10.dp))
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        text = if (block.length > 700) block.take(700).trimEnd() + "…" else block,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                // A link post's address is the whole point of it, and the API
                // keeps it out of the body, so it gets its own line.
                if (post.url.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    LinkLine(url = post.url, accent = accent)
                }

                val footer = buildList {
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

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onLike != null) {
                        IconButton(onClick = onLike) {
                            Icon(
                                imageVector = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = if (liked) "Unlike" else "Like",
                                tint = if (liked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                    if (onSend != null) {
                        Hint(tip = "Send this post in a message") {
                            IconButton(onClick = onSend) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send this post in a message",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }
                    }
                    when {
                        actions != null -> ReblogButton(
                            actions = actions,
                            post = post,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        onReblog != null -> IconButton(onClick = onReblog) {
                            Icon(
                                imageVector = Icons.Filled.Repeat,
                                contentDescription = "Reblog",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (post.noteCount > 0) {
                        Text(
                            text = "${post.noteCount} notes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Every image a post carries but `photos` does not: the pictures that arrived
 * inside a reblog's HTML. Emoji spans are filtered out, because Tumblr serves
 * custom emoji as small images and they would render as post images.
 */
/**
 * The posting blog's picture, in the top right of its card. The letter sits
 * underneath, so a blog whose avatar does not load still shows something.
 */
@Composable
internal fun BlogAvatar(
    blog: String,
    size: androidx.compose.ui.unit.Dp = 52.dp,
    onOpen: Boolean = true,
) {
    val viewing = androidx.compose.runtime.remember(blog) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val avatar = "https://api.tumblr.com/v2/blog/" + blog + "/avatar/512"
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (onOpen) {
                    Modifier.clickable { viewing.value = true }
                } else {
                    Modifier
                },
            )
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = blog.take(1).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AsyncImage(
            model = "https://api.tumblr.com/v2/blog/" + blog + "/avatar/64",
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
    }
    if (viewing.value) {
        ImageViewer(
            images = listOf(MediaRef(url = avatar, downloadUrl = avatar)),
            start = 0,
            onClose = { viewing.value = false },
        )
    }
}

/** The address of a link post, tappable, with the scheme trimmed for reading. */
@Composable
internal fun LinkLine(url: String, accent: Color) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val shown = url.removePrefix("https://").removePrefix("http://").trimEnd('/')
    Text(
        text = shown,
        style = MaterialTheme.typography.bodySmall,
        color = accent,
        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
        maxLines = 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                runCatching {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(url),
                        ),
                    )
                }
            },
    )
}

/**
 * The text to show for a post. On a reblog, the flattened `body` is the whole
 * chain with bare usernames between the parts, so it reads as a column of names
 * on a phone. When a trail exists the root entry and the newest entry are shown
 * instead, which keeps the context without the name stack.
 */
internal fun textBlocks(post: TumblrPost): List<String> {
    val trail = post.trail.mapNotNull { entry ->
        htmlToText(entry.content).takeIf { it.isNotBlank() }
    }.distinct()
    if (trail.isNotEmpty()) {
        val root = trail.first()
        val newest = trail.last()
        return if (trail.size > 1 && newest != root) listOf(root, newest) else listOf(root)
    }
    val raw = post.body?.takeIf { it.isNotBlank() }
        ?: post.summary?.takeIf { it.isNotBlank() }
        ?: post.caption?.takeIf { it.isNotBlank() }
        ?: post.description?.takeIf { it.isNotBlank() }
        ?: return emptyList()
    return listOf(htmlToText(raw)).filter { it.isNotBlank() }
}

/** Every generation of the chain, for the post detail screen. */
internal fun fullChain(post: TumblrPost): List<Pair<String, String>> {
    val entries = post.trail.mapNotNull { entry ->
        val text = htmlToText(entry.content)
        if (text.isBlank()) null else (entry.blog?.name.orEmpty() to text)
    }
    if (entries.isNotEmpty()) return entries
    return textBlocks(post).map { post.blogName to it }
}

/**
 * HTML to plain text, with two cleanups that Tumblr's post format needs. The
 * same sentence often arrives twice in one entry, once in a heading and once as
 * the linked body, so identical adjacent paragraphs are collapsed.
 */
internal fun htmlToText(html: String): String {
    val flat = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
    val paragraphs = flat.split("\n")
        // Tumblr puts custom emoji in as image spans, which stringify to U+FFFC
        // and draw on a phone as an empty box. Drop the placeholder rather than
        // printing the box.
        .map { it.replace("\uFFFC", "").trim() }
        .filter { it.isNotEmpty() }
    val collapsed = mutableListOf<String>()
    for (line in paragraphs) {
        if (collapsed.lastOrNull() != line) collapsed.add(line)
    }
    return collapsed.joinToString("\n")
}

internal fun formatDate(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return ""
    val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    return Instant.ofEpochSecond(timestampSeconds).atZone(ZoneId.systemDefault()).format(formatter)
}
