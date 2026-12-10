package dev.venus.embr.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.Notices
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import kotlinx.coroutines.launch

/**
 * Follow or unfollow a blog.
 *
 * Tumblr reports following only as a list, not as a flag on a blog, so the list
 * is fetched once per session and kept in `AppCache.following`. The button reads
 * and writes that same list, which keeps two buttons for the same blog in step
 * without a second request.
 */
@Composable
fun FollowButton(
    api: TumblrApi,
    session: Session,
    blog: String,
    modifier: Modifier = Modifier,
) {
    if (blog.isBlank() || blog.equals(session.blogName, ignoreCase = true)) return

    var busy by remember(blog) { mutableStateOf(false) }
    var following by remember(blog) {
        mutableStateOf(AppCache.following.value.any { it.name.equals(blog, ignoreCase = true) })
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(blog, session.token) {
        if (AppCache.following.value.isEmpty()) {
            runCatching { api.following(session) }.getOrNull()?.let { page ->
                AppCache.following.value = page.blogs
                AppCache.followingTotal.value = page.total
                following = page.blogs.any { it.name.equals(blog, ignoreCase = true) }
            }
        } else {
            following = AppCache.following.value.any { it.name.equals(blog, ignoreCase = true) }
        }
    }

    OutlinedButton(
        modifier = modifier,
        enabled = !busy,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
        onClick = {
            busy = true
            scope.launch {
                val wanted = !following
                runCatching {
                    if (wanted) api.follow(session, blog) else api.unfollow(session, blog)
                }.onSuccess {
                    following = wanted
                    val current = AppCache.following.value
                    AppCache.following.value = if (wanted) {
                        current + dev.venus.embr.data.FollowedBlog(name = blog)
                    } else {
                        current.filterNot { it.name.equals(blog, ignoreCase = true) }
                    }
                    Notices.show(if (wanted) "Following $blog" else "Unfollowed $blog")
                }.onFailure {
                    Notices.show(it.message ?: "could not change that follow")
                }
                busy = false
            }
        },
    ) {
        Text(
            text = when {
                busy -> "Working"
                following -> "Following"
                else -> "Follow"
            },
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
