package dev.venus.embr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.Conversation
import dev.venus.embr.data.Message
import dev.venus.embr.data.MessagesApi
import dev.venus.embr.data.MessengerSession
import kotlinx.coroutines.launch

/**
 * The Messages tab, drawn from the messenger API instead of a WebView.
 *
 * The bearer token comes from the messenger page the app loads offscreen, so
 * this behaves like the web client without showing it. When the token cannot be
 * read the tab falls back to the WebView messenger, which is still the last
 * resort rather than an error screen.
 */
@Composable
fun MessagesTab(myBlog: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var conversations by remember { mutableStateOf<List<Conversation>>(emptyList()) }
    var openConversation by remember { mutableStateOf<Conversation?>(null) }
    var webThread by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(myBlog, reload) {
        loading = true
        failed = false
        // Reading the token waits on a WebView, so it must not hold the main thread.
        val bearer = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            MessagesApi.ensureToken(context, myBlog)
        }
        if (bearer == null) {
            android.util.Log.w("EmbrMsg", "no messenger token")
            failed = true
            loading = false
            return@LaunchedEffect
        }
        runCatching { MessagesApi.conversations(myBlog) }
            .onSuccess {
                android.util.Log.i("EmbrMsg", "conversations: " + it.size)
                conversations = it
            }
            .onFailure {
                android.util.Log.w("EmbrMsg", "list failed: " + it)
                failed = true
            }
        loading = false
    }

    if (failed || webThread != null) {
        MessagesScreen(modifier)
        return
    }

    val current = openConversation
    if (current != null) {
        ConversationScreen(
            myBlog = myBlog,
            conversation = current,
            onBack = { openConversation = null; reload++ },
            modifier = modifier,
        )
        return
    }

    Column(modifier.fillMaxSize()) {
        Text(
            text = "Messages",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
        )
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            conversations.isEmpty() -> Text(
                text = "No conversations yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )

            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(conversations, key = { it.id }) { conversation ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                // Reading a thread means the messenger page, which
                                // already opens on the right conversation. Fetching
                                // messages over the API returned an empty list, so
                                // the thread stays in the page that can show it.
                                MessengerSession.openConversation(conversation.blog)
                                webThread = conversation.blog
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = conversation.blog.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                text = conversation.blog,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (conversation.unread > 0) FontWeight.Bold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (conversation.snippet.isNotBlank()) {
                                Text(
                                    text = conversation.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (conversation.unread > 0) {
                            Text(
                                text = conversation.unread.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationScreen(
    myBlog: String,
    conversation: Conversation,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<Message>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    suspend fun load() {
        runCatching { MessagesApi.thread(myBlog, conversation.id) }
            .onSuccess { messages = it }
            .onFailure { failure = it.message }
        loading = false
    }

    LaunchedEffect(conversation.id) { load() }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to conversations",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = conversation.blog.ifBlank { "Conversation" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                messages.isEmpty() -> Text(
                    text = failure ?: "Nothing here yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )

                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(messages, key = { it.id }) { message ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.78f)
                                    .background(
                                        if (message.mine) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                    .padding(12.dp),
                            ) {
                                Column {
                                    if (!message.mine && message.blog.isNotBlank()) {
                                        Text(
                                            text = message.blog,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = message.body.ifBlank { "(not shown)" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                label = { Text("Message") },
                maxLines = 4,
            )
            TextButton(
                enabled = draft.isNotBlank() && !sending && conversation.canSend,
                onClick = {
                    sending = true
                    scope.launch {
                        runCatching {
                            MessagesApi.sendText(myBlog, conversation.id, conversation.blog, draft)
                        }.onSuccess {
                            draft = ""
                            load()
                        }.onFailure { failure = it.message }
                        sending = false
                    }
                },
            ) { Text("Send") }
        }
    }
}
