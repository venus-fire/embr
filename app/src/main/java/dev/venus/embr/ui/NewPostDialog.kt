package dev.venus.embr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.venus.embr.data.Notices
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import kotlinx.coroutines.launch

private enum class PostKind(val label: String, val type: String) {
    Text("Text", "text"),
    Quote("Quote", "quote"),
    Link("Link", "link"),
}

/**
 * Writing a new post, as a full screen of its own.
 *
 * A dialog can be dismissed by a tap outside it or by the back gesture, and
 * losing half-written work to that is not recoverable. This fills the window,
 * ignores taps outside and the back gesture, and only closes through the X,
 * which asks first when anything has been entered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPostDialog(
    api: TumblrApi,
    session: Session,
    onDismiss: () -> Unit,
    onPosted: () -> Unit,
    initialMedia: List<android.net.Uri> = emptyList(),
) {
    var kind by remember { mutableStateOf(PostKind.Text) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf(initialMedia) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val hasContent = title.isNotBlank() || body.isNotBlank() || source.isNotBlank() ||
        url.isNotBlank() || description.isNotBlank() || tags.isNotBlank() || media.isNotEmpty()
    val canPost = when (kind) {
        PostKind.Text -> title.isNotBlank() || body.isNotBlank() || media.isNotEmpty()
        PostKind.Quote -> body.isNotBlank() || media.isNotEmpty()
        PostKind.Link -> url.isNotBlank() || media.isNotEmpty()
    }

    fun requestClose() {
        if (busy) return
        if (hasContent) confirmDiscard = true else onDismiss()
    }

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
                    TopAppBar(
                        title = { Text("New post") },
                        navigationIcon = {
                            IconButton(onClick = { requestClose() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Close")
                            }
                        },
                        actions = {
                            TextButton(
                                enabled = canPost && !busy,
                                onClick = {
                                    busy = true
                                    val fields = buildList {
                                        if (tags.isNotBlank()) add("tags" to tags.trim())
                                        if (media.isNotEmpty()) {
                                            // Pictures make it a photo post and the
                                            // text becomes the caption.
                                            val caption = listOf(title, body)
                                                .filter { it.isNotBlank() }
                                                .joinToString("\n\n")
                                            if (caption.isNotBlank()) add("caption" to caption)
                                            return@buildList
                                        }
                                        when (kind) {
                                            PostKind.Text -> {
                                                if (title.isNotBlank()) add("title" to title.trim())
                                                add("body" to body)
                                            }

                                            PostKind.Quote -> {
                                                add("quote" to body)
                                                if (source.isNotBlank()) add("source" to source.trim())
                                            }

                                            PostKind.Link -> {
                                                add("url" to url.trim())
                                                if (title.isNotBlank()) add("title" to title.trim())
                                                if (description.isNotBlank()) {
                                                    add("description" to description)
                                                }
                                            }
                                        }
                                    }
                                    scope.launch {
                                        runCatching {
                                            val pictures = media.map { uri ->
                                                readImageForUpload(context, uri)
                                            }
                                            api.createPost(
                                                session = session,
                                                blog = session.blogName,
                                                type = if (pictures.isNotEmpty()) "photo" else kind.type,
                                                fields = fields,
                                                images = pictures,
                                            )
                                        }.onSuccess {
                                            busy = false
                                            Notices.show("Posted to ${session.blogName}")
                                            onPosted()
                                        }.onFailure {
                                            busy = false
                                            Notices.show(it.message ?: "the post did not go through")
                                        }
                                    }
                                },
                            ) { Text(if (busy) "Posting" else "Post") }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PostKind.entries.forEach { option ->
                            FilterChip(
                                selected = kind == option,
                                onClick = { kind = option },
                                label = { Text(option.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    when (kind) {
                        PostKind.Text -> {
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                label = { Text("Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = body,
                                onValueChange = { body = it },
                                label = { Text("Text") },
                                minLines = 6,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        PostKind.Quote -> {
                            OutlinedTextField(
                                value = body,
                                onValueChange = { body = it },
                                label = { Text("Quote") },
                                minLines = 5,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = source,
                                onValueChange = { source = it },
                                label = { Text("Who said it") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        PostKind.Link -> {
                            OutlinedTextField(
                                value = url,
                                onValueChange = { url = it },
                                label = { Text("Link") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                label = { Text("Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it },
                                label = { Text("Description") },
                                minLines = 3,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    MediaStrip(uris = media, onChange = { media = it })
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = tags,
                        onValueChange = { tags = it },
                        label = { Text("Tags, separated by commas") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Posting to ${session.blogName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this post?") },
            text = { Text("Nothing has been sent to Tumblr yet.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onDismiss()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep writing") }
            },
        )
    }
}
