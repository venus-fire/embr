package dev.venus.embr.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.AsyncImage
import dev.venus.embr.data.TumblrPost

/**
 * One post, full text. The feed card cuts bodies at 700 characters and shows
 * only the root and newest generation of a reblog; this screen is where the
 * whole chain lives, which is also what the later like and reblog actions will
 * need post context for.
 */
@Composable
fun PostDetailScreen(
    post: TumblrPost,
    colours: BlogColours?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val accent = colours?.accent ?: MaterialTheme.colorScheme.primary
    val context = LocalContext.current

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onBack) { Text("Back") }
            Box(Modifier.weight(1f))
            if (post.postUrl.isNotBlank()) {
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, post.postUrl.toUri())
                    runCatching { context.startActivity(intent) }
                }) { Text("Open on Tumblr") }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            item {
                Text(
                    text = post.blogName,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(formatDate(post.timestamp))
                        if (post.type.isNotBlank() && post.type != "text") append("   ·   ${post.type}")
                        if (post.noteCount > 0) append("   ·   ${post.noteCount} notes")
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

            if (post.photos.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        post.photos.forEach { photo ->
                            val url = photo.urlAtLeast(720)
                            if (url.isNotBlank()) {
                                AsyncImage(
                                    model = url,
                                    contentDescription = photo.caption.takeIf { it.isNotBlank() },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentScale = ContentScale.FillWidth,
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
                Text(
                    text = "Notes, likes and reblogs are not built yet. " +
                        "This screen is where they will go.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
