package dev.venus.embr.ui

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.venus.embr.data.MessengerSession

/**
 * Direct messages.
 *
 * Tumblr exposes no messaging endpoint in the v2 API, and the web client's
 * messaging API needs a logged-in browser session rather than an OAuth token.
 * Shipping the session cookie inside the app would hand full account control to
 * anyone who unpacks the APK, so this screen loads Tumblr's own web messenger in
 * a WebView instead. It is the real conversation view, and it shares the web
 * session the OAuth sign-in left behind, so it opens already signed in.
 *
 * The WebView belongs to [MessengerSession] and outlives this screen. Switching
 * tabs detaches it and coming back re-attaches the same page, so the
 * conversation you were reading and the scroll position stay put.
 */
@Composable
fun MessagesScreen(modifier: Modifier = Modifier) {
    var view by remember { mutableStateOf<WebView?>(null) }

    BackHandler(enabled = view?.canGoBack() == true) {
        view?.goBack()
    }

    // The keyboard resizes this screen instead of shifting the whole app, so the
    // WebView's own message field stays visible above it.
    // The window already resizes for the keyboard, so no imePadding here: adding
    // it on top pushed the whole screen up twice.
    Column(modifier.fillMaxSize()) {
        Text(
            text = "Messages",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp),
        )

        val openBlog = LocalOpenBlog.current
        val blog = MessengerSession.currentBlog
        if (blog != null) {
            TextButton(onClick = { openBlog(blog) }) {
                Text("Open $blog in Embr")
            }
        }

        val pending = MessengerSession.pendingConversation.value
        androidx.compose.runtime.LaunchedEffect(pending, view) {
            if (pending == null) return@LaunchedEffect
            val target = MessengerSession.consumeConversation() ?: return@LaunchedEffect
            val page = view ?: return@LaunchedEffect
            // The messenger keeps one page alive across tabs, so a conversation
            // asked for from a blog is a navigation inside that page.
            page.loadUrl(MessengerSession.conversationUrl(target))
        }

        AndroidView(
            // Only the page shrinks for the keyboard; the header and the bottom
            // bar stay where they are.
            modifier = Modifier.fillMaxWidth().weight(1f, fill = true).imePadding(),
            factory = { context ->
                MessengerSession.obtain(context).also { view = it }
            },
            update = { attached -> view = attached },
        )

        if (MessengerSession.failed) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "The messenger did not load.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
                TextButton(onClick = { MessengerSession.reload() }) { Text("Try again") }
            }
        }
    }
}
