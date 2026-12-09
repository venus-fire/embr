package dev.venus.embr.ui

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Downloads a post's media into the phone's Downloads folder. From Android 10
 * this needs no permission at all; below that the file goes to the app's own
 * external downloads directory, which every file manager can still reach.
 */
suspend fun saveToDownloads(
    context: Context,
    url: String,
    isVideo: Boolean,
): String = withContext(Dispatchers.IO) {
    val name = fileNameFor(url, isVideo)
    val mime = when {
        isVideo -> "video/mp4"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".gif", true) -> "image/gif"
        name.endsWith(".webp", true) -> "image/webp"
        else -> "image/jpeg"
    }

    val request = Request.Builder().url(url).header("User-Agent", "Embr/0.1 (Android)").build()
    val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("download answered ${response.code}")
        val body = response.body ?: throw IOException("empty response")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Embr")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IOException("could not create the download entry")
            resolver.openOutputStream(uri)?.use { out -> body.byteStream().copyTo(out) }
                ?: throw IOException("could not open the download entry")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                "Embr",
            ).apply { mkdirs() }
            val file = File(dir, name)
            file.outputStream().use { out -> body.byteStream().copyTo(out) }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null)
        }
    }
    name
}

private fun fileNameFor(url: String, isVideo: Boolean): String {
    val clean = url.substringBefore('?').substringBefore('#')
    val raw = clean.substringAfterLast('/').ifBlank { "media" }
    val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val hasExtension = safe.contains('.')
    val withExtension = when {
        hasExtension -> safe
        isVideo -> "$safe.mp4"
        else -> "$safe.jpg"
    }
    return withTimestamp(withExtension)
}

private fun withTimestamp(name: String): String {
    val stamp = System.currentTimeMillis()
    val dot = name.lastIndexOf('.')
    return if (dot <= 0) "${name}_$stamp" else {
        name.substring(0, dot) + "_" + stamp + name.substring(dot)
    }
}

/**
 * An image or a video inside a post. Tapping a video plays it in place, tapping
 * a photo calls [onClick], and holding either one saves it to Downloads, which
 * is the gesture the request asked for.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InlineMedia(
    url: String,
    isVideo: Boolean = false,
    thumbnailUrl: String = "",
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember(url) { mutableStateOf(false) }
    var saving by remember(url) { mutableStateOf(false) }

    val save: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch {
                val result = runCatching { saveToDownloads(context, url, isVideo) }
                val message = result.fold(
                    onSuccess = { "Saved $it to Downloads/Embr" },
                    onFailure = { "Could not save: ${it.message ?: "unknown error"}" },
                )
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                saving = false
            }
        }
    }

    Box(
        modifier = modifier.combinedClickable(
            onClick = {
                if (isVideo) playing = true else onClick?.invoke()
            },
            onLongClick = save,
        ),
    ) {
        if (isVideo && playing) {
            AndroidView(
                factory = { ctx ->
                    android.widget.VideoView(ctx).apply {
                        setVideoURI(Uri.parse(url))
                        val controller = android.widget.MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        start()
                    }
                },
                modifier = Modifier.fillMaxWidth().fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = if (isVideo && thumbnailUrl.isNotBlank()) thumbnailUrl else url,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
            if (isVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(56.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}
