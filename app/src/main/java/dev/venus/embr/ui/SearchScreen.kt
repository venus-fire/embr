package dev.venus.embr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.venus.embr.data.AppSettings
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrPost
import kotlinx.coroutines.launch

/**
 * One field, two searches. The feed side filters the posts already in memory and
 * costs nothing; Tumblr side asks for posts carrying a tag.
 */
@Composable
fun SearchScreen(
    api: TumblrApi,
    session: Session,
    loaded: List<TumblrPost>,
    actions: PostActions,
    onOpenPost: (TumblrPost) -> Unit,
    onClose: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember(context) { AppSettings(context) }
    var query by remember { mutableStateOf("") }
    var allTumblr by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<TumblrPost>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val cache = remember(api) { BlogColorCache(api) }

    // Local results, recomputed as the query changes.
    val filtered = remember(query, loaded) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) emptyList() else loaded.filter { post ->
            post.blogName.contains(needle, true) ||
                post.summary?.contains(needle, true) == true ||
                post.title?.contains(needle, true) == true ||
                post.tags.any { it.contains(needle, true) }
        }
    }

    fun runOnline() {
        val tag = query.trim()
        if (tag.isEmpty()) return
        searching = true
        failure = null
        scope.launch {
            try {
                results = api.tagged(tag)
            } catch (error: Exception) {
                failure = readableFailure(error)
                results = emptyList()
            }
            searching = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(horizontal = 4.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = if (allTumblr) "Search a tag" else "Filter this feed",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            if (allTumblr) failure = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = if (allTumblr) ImeAction.Search else ImeAction.Done,
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSearch = { if (allTumblr) runOnline() },
                            onDone = { if (allTumblr) runOnline() },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModeChip("This feed", selected = !allTumblr) { allTumblr = false }
            ModeChip("All of Tumblr", selected = allTumblr) {
                allTumblr = true
                if (query.isNotBlank()) runOnline()
            }
        }

        Spacer(Modifier.height(10.dp))

        val shown = if (allTumblr) results else filtered
        val hidden = settings.blockedTags
        val visible = shown.filter { post ->
            hidden.isEmpty() || post.tags.none { tag ->
                hidden.any { blocked -> blocked.equals(tag, ignoreCase = true) }
            }
        }

        when {
            searching -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            failure != null -> Text(
                text = failure.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            query.isBlank() -> Text(
                text = if (allTumblr) {
                    "Type a tag and press search. Tumblr returns the newest posts carrying it."
                } else {
                    "Type to filter the posts already loaded in this feed."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            visible.isEmpty() -> Text(
                text = "Nothing here matches that.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(visible, key = { it.idString.ifEmpty { it.id.toString() } }) { post ->
                    PostCard(
                        post = post,
                        showBlog = true,
                        colors = cardColors(
                            blog = post.blogName,
                            theme = cache.themeOf(post.blogName),
                            base = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                        liked = actions.isLiked(post),
                        onLike = { actions.toggleLike(post) },
                        actions = actions,
                        onDoubleTap = { actions.toggleLike(post) },
                        onClick = { onOpenPost(post) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val background = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val textColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = textColor,
        modifier = Modifier
            .background(background, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
