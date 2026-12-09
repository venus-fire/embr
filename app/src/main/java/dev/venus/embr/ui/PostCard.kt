package dev.venus.embr.ui

import android.text.Html
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.venus.embr.data.TumblrPost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One post. Shared by the blog timeline and the dashboard so the two feeds
 * cannot drift apart. On the dashboard [showBlog] carries the attribution,
 * which is the only thing the two feeds display differently.
 */
@Composable
fun PostCard(post: TumblrPost, showBlog: Boolean = false) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (showBlog && post.blogName.isNotBlank()) {
                Text(
                    text = post.blogName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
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

            textBlocks(post).forEachIndexed { index, block ->
                if (index > 0) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surface)
                    Spacer(Modifier.height(10.dp))
                } else {
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    text = if (block.length > 700) block.take(700).trimEnd() + "…" else block,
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

/**
 * The text to show for a post. On a reblog, the flattened `body` is the whole
 * chain with bare usernames between the parts, so it reads as a column of names
 * on a phone. When a trail exists the root entry and the newest entry are shown
 * instead, which keeps the context without the name stack.
 */
private fun textBlocks(post: TumblrPost): List<String> {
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
        ?: return emptyList()
    return listOf(htmlToText(raw)).filter { it.isNotBlank() }
}

/**
 * HTML to plain text, with two cleanups that Tumblr's post format needs. The
 * same sentence often arrives twice in one entry, once in a heading and once as
 * the linked body, so identical adjacent paragraphs are collapsed.
 */
private fun htmlToText(html: String): String {
    val flat = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
    val paragraphs = flat.split("\n")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    val collapsed = mutableListOf<String>()
    for (line in paragraphs) {
        if (collapsed.lastOrNull() != line) collapsed.add(line)
    }
    return collapsed.joinToString("\n")
}

private fun formatDate(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return ""
    val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    return Instant.ofEpochSecond(timestampSeconds).atZone(ZoneId.systemDefault()).format(formatter)
}
