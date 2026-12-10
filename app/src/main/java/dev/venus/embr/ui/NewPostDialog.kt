package dev.venus.embr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
 * Writing a new post on the account's own blog.
 *
 * Three kinds, because those are the ones the API accepts from a form without a
 * media upload: text with an optional title, a quote with its source, and a link
 * with a title and a description. Tags apply to all three.
 */
@Composable
fun NewPostDialog(
    api: TumblrApi,
    session: Session,
    onDismiss: () -> Unit,
    onPosted: () -> Unit,
) {
    var kind by remember { mutableStateOf(PostKind.Text) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val canPost = when (kind) {
        PostKind.Text -> title.isNotBlank() || body.isNotBlank()
        PostKind.Quote -> body.isNotBlank()
        PostKind.Link -> url.isNotBlank()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("New post") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PostKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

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
                            minLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    PostKind.Quote -> {
                        OutlinedTextField(
                            value = body,
                            onValueChange = { body = it },
                            label = { Text("Quote") },
                            minLines = 4,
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

                Spacer(Modifier.height(8.dp))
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
            }
        },
        confirmButton = {
            TextButton(
                enabled = canPost && !busy,
                onClick = {
                    busy = true
                    val fields = buildMap {
                        if (tags.isNotBlank()) put("tags", tags.trim())
                        when (kind) {
                            PostKind.Text -> {
                                if (title.isNotBlank()) put("title", title.trim())
                                put("body", body)
                            }

                            PostKind.Quote -> {
                                put("quote", body)
                                if (source.isNotBlank()) put("source", source.trim())
                            }

                            PostKind.Link -> {
                                put("url", url.trim())
                                if (title.isNotBlank()) put("title", title.trim())
                                if (description.isNotBlank()) put("description", description)
                            }
                        }
                    }
                    scope.launch {
                        runCatching {
                            api.createPost(
                                session = session,
                                blog = session.blogName,
                                type = kind.type,
                                fields = fields,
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
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
