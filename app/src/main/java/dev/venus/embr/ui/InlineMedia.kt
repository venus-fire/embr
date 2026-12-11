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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.venus.embr.data.AudioPlayer
import dev.venus.embr.data.AudioTrack
import dev.venus.embr.data.TumblrPost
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
    isVideo: Boolean = false,
    isAudio: Boolean = false,
): String = withContext(Dispatchers.IO) {
    val name = fileNameFor(url, isVideo || isAudio, isAudio)
    val mime = when {
        isAudio -> "audio/mpeg"
        isVideo -> "video/mp4"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".gif", true) -> "image/gif"
        name.endsWith(".webp", true) -> "image/webp"
        else -> "image/jpeg"
    }

    val request = Request.Builder().url(url).header("User-Agent", "Embr/0.1 (Android)").build()
    val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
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
                ?: throw IOException("the phone would not create the file")
            resolver.openOutputStream(uri)?.use { out -> body.byteStream().copyTo(out) }
                ?: throw IOException("the phone would not open the file")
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

private fun fileNameFor(url: String, isMedia: Boolean, isAudio: Boolean): String {
    val clean = url.substringBefore('?').substringBefore('#')
    val raw = clean.substringAfterLast('/').ifBlank { "media" }
    val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val withExtension = when {
        safe.contains('.') -> safe
        isAudio -> "$safe.mp3"
        isMedia -> "$safe.mp4"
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

/** Saves [url] and tells the user where it went. */
@Composable
private fun rememberSaver(): (String, Boolean, Boolean) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) {
        { url: String, isVideo: Boolean, isAudio: Boolean ->
            scope.launch {
                val result = runCatching { saveToDownloads(context, url, isVideo, isAudio) }
                result.onSuccess { Haptics.tap(context) }
                val message = result.fold(
                    onSuccess = { "Saved $it to Downloads/Embr" },
                    onFailure = { "Could not save: ${it.message ?: "unknown error"}" },
                )
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }
}

/**
 * An image inside a post.
 *
 * It sizes itself from the picture's own proportions, so nothing is stretched
 * or left with empty bands, and it never grows past 90 percent of the screen
 * height: beyond that it is cut and a prompt says the whole picture is a tap
 * away. Tapping opens the full screen viewer on this image.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InlineImage(
    image: MediaRef,
    images: List<MediaRef>,
    index: Int,
    post: TumblrPost? = null,
    onDoubleTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showViewer by remember(image.url) { mutableStateOf(false) }
    var measuredRatio by remember(image.url) { mutableStateOf(0f) }
    val save = rememberSaver()
    val config = LocalConfiguration.current
    val availableWidth = (config.screenWidthDp.dp - 56.dp).coerceAtLeast(140.dp)
    val maxHeight = config.screenHeightDp.dp * 0.9f

    val ratio = when {
        image.width > 0 && image.height > 0 -> image.width.toFloat() / image.height.toFloat()
        measuredRatio > 0f -> measuredRatio
        else -> 0f
    }
    val naturalHeight = if (ratio > 0f) availableWidth / ratio else 0.dp
    val capped = ratio > 0f && naturalHeight > maxHeight
    val fixedHeight: Dp? = when {
        ratio <= 0f -> null
        capped -> maxHeight
        else -> naturalHeight
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (fixedHeight != null) Modifier.height(fixedHeight) else Modifier)
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = { showViewer = true },
                // A double tap likes the post, the gesture the official app
                // uses; one tap still opens the image.
                onDoubleClick = onDoubleTap ?: { showViewer = true },
                onLongClick = { save(image.downloadUrl, false, false) },
            ),
    ) {
        AsyncImage(
            model = image.url,
            contentDescription = image.caption.takeIf { it.isNotBlank() },
            modifier = if (fixedHeight != null) {
                Modifier.fillMaxSize()
            } else {
                // Until its real proportions are known the picture sets its own
                // height, which is what stops a short, wide image from sitting
                // inside a tall empty band.
                Modifier.fillMaxWidth()
            },
            contentScale = ContentScale.FillWidth,
            onSuccess = { state ->
                val size = state.painter.intrinsicSize
                if (size.width > 0f && size.height > 0f && measuredRatio <= 0f) {
                    measuredRatio = size.width / size.height
                }
            },
        )

        if (capped) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    ),
            )
            Text(
                text = "Tap to see the whole image",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            )
        }

        if (images.size > 1) {
            Text(
                text = "${index + 1}/${images.size}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }

    if (showViewer) {
        ImageViewer(images = images, start = index, post = post) { showViewer = false }
    }
}

/**
 * A video in a card. An mp4 plays in place. An embedded player has no file
 * behind it, so its thumbnail is shown and tapping it opens the post.
 */
@Composable
fun InlineVideo(
    video: VideoRef,
    modifier: Modifier = Modifier,
    onOpenPost: (() -> Unit)? = null,
) {
    var playing by remember(video.url) { mutableStateOf(false) }
    var measuredRatio by remember(video.url) { mutableStateOf(0f) }
    val save = rememberSaver()
    val config = LocalConfiguration.current
    val availableWidth = (config.screenWidthDp.dp - 56.dp).coerceAtLeast(140.dp)
    val maxHeight = config.screenHeightDp.dp * 0.62f

    val ratio = when {
        video.width > 0 && video.height > 0 -> video.width.toFloat() / video.height.toFloat()
        measuredRatio > 0f -> measuredRatio
        else -> 0f
    }
    val fixedHeight: Dp? = if (ratio > 0f) {
        (availableWidth / ratio).coerceAtMost(maxHeight)
    } else {
        null
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (fixedHeight != null) Modifier.height(fixedHeight) else Modifier)
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = {
                    if (video.isPlayable) playing = true else onOpenPost?.invoke()
                },
                onLongClick = {
                    if (video.isPlayable) save(video.url, true, false)
                },
            ),
    ) {
        if (playing && video.isPlayable) {
            AndroidView(
                factory = { ctx ->
                    android.widget.VideoView(ctx).apply {
                        setVideoURI(Uri.parse(video.url))
                        val controller = android.widget.MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        start()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = video.thumbnailUrl.ifBlank { video.url },
                contentDescription = "Video",
                modifier = if (fixedHeight != null) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxWidth()
                },
                contentScale = ContentScale.FillWidth,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f && measuredRatio <= 0f) {
                        measuredRatio = size.width / size.height
                    }
                },
            )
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

/**
 * Full screen viewer. Every image in the post is a page: swipe sideways to move
 * between them, swipe down to close, double tap to zoom, drag to pan while
 * zoomed, and hold to save.
 */
@Composable
fun ImageViewer(
    images: List<MediaRef>,
    start: Int,
    post: TumblrPost? = null,
    onClose: () -> Unit,
) {
    if (images.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = start.coerceIn(0, images.lastIndex),
        pageCount = { images.size },
    )
    var dragY by remember { mutableStateOf(0f) }
    var savingAll by remember { mutableStateOf(false) }
    // The zoom is animated so a double tap eases in and out instead of snapping.
    val scaleAnim = remember { Animatable(1f) }
    val zoomSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    val save = rememberSaver()

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = (1f - dragY / 1400f).coerceIn(0.4f, 1f)))
                .pointerInput(pagerState.currentPage, scaleAnim.value) {
                    if (scaleAnim.value > 1f) {
                        detectDragGestures { change, pan ->
                            // Pan stops at the screen edges rather than letting
                            // the picture be dragged into empty space.
                            val limitX = screenWidthPx * (scaleAnim.value - 1f) / 2f
                            val limitY = screenHeightPx * (scaleAnim.value - 1f) / 2f
                            offsetX = (offsetX + pan.x).coerceIn(-limitX, limitX)
                            offsetY = (offsetY + pan.y).coerceIn(-limitY, limitY)
                            change.consume()
                        }
                    } else {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragY > 180f) onClose() else dragY = 0f
                            },
                            onDragCancel = { dragY = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                dragY = (dragY + dragAmount).coerceAtLeast(0f)
                                change.consume()
                            },
                        )
                    }
                },
        ) {
            HorizontalPager(
                state = pagerState,
                // While zoomed the drag belongs to panning, not to paging.
                userScrollEnabled = scaleAnim.value <= 1f,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = dragY },
            ) { page ->
                AsyncImage(
                    model = images[page].url,
                    contentDescription = images[page].caption.takeIf { it.isNotBlank() },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scaleAnim.value
                            scaleY = scaleAnim.value
                            translationX = offsetX
                            translationY = offsetY
                        }
                        .pointerInput(images[page].url, scaleAnim.value) {
                            detectTapGestures(
                                onDoubleTap = { tap ->
                                    if (scaleAnim.value > 1f) {
                                        scope.launch {
                                            launch { animate(offsetX, 0f, animationSpec = zoomSpec) { v, _ -> offsetX = v } }
                                            launch { animate(offsetY, 0f, animationSpec = zoomSpec) { v, _ -> offsetY = v } }
                                            scaleAnim.animateTo(1f, zoomSpec)
                                        }
                                    } else {
                                        // Zoom towards the point that was tapped, so
                                        // the detail under the finger stays under it.
                                        val target = 2.5f
                                        val limitX = screenWidthPx * (target - 1f) / 2f
                                        val limitY = screenHeightPx * (target - 1f) / 2f
                                        val toX = ((screenWidthPx / 2f) - tap.x) * (target - 1f)
                                        val toY = ((screenHeightPx / 2f) - tap.y) * (target - 1f)
                                        val endX = toX.coerceIn(-limitX, limitX)
                                        val endY = toY.coerceIn(-limitY, limitY)
                                        scope.launch {
                                            launch { animate(offsetX, endX, animationSpec = zoomSpec) { v, _ -> offsetX = v } }
                                            launch { animate(offsetY, endY, animationSpec = zoomSpec) { v, _ -> offsetY = v } }
                                            scaleAnim.animateTo(target, zoomSpec)
                                        }
                                    }
                                },
                                onLongPress = { save(images[page].url, false, false) },
                            )
                        },
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (post != null) {
                    TextButton(
                        onClick = {
                            if (savingAll) return@TextButton
                            savingAll = true
                            scope.launch {
                                val targets = buildList {
                                    images.forEach { add(Triple(it.downloadUrl, false, false)) }
                                    postVideo(post)?.takeIf { it.isPlayable }?.let {
                                        add(Triple(it.url, true, false))
                                    }
                                    if (post.playableAudioUrl.isNotBlank()) {
                                        add(Triple(post.playableAudioUrl, false, true))
                                    }
                                }
                                var saved = 0
                                for ((url, isVideo, isAudio) in targets) {
                                    runCatching {
                                        saveToDownloads(context, url, isVideo, isAudio)
                                    }.onSuccess { saved++ }
                                }
                                if (saved > 0) Haptics.tap(context)
                                val message = if (saved == targets.size) {
                                    "Saved $saved files to Downloads/Embr"
                                } else {
                                    "Saved $saved of ${targets.size} files"
                                }
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                savingAll = false
                            }
                        },
                    ) {
                        Text(
                            text = if (savingAll) "Saving..." else "Save all",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                IconButton(
                    onClick = { save(images[pagerState.currentPage].downloadUrl, false, false) },
                ) {
                    Icon(Icons.Filled.Download, contentDescription = "Save image", tint = Color.White)
                }
            }
            if (images.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1} of ${images.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp),
                )
            }
        }
    }
}

/**
 * An audio post, drawn as a short card: title, artist, play button and a
 * download. Starting one hands it to [AudioPlayer], which keeps playing after
 * the card scrolls away.
 */
@Composable
fun AudioPostCard(post: TumblrPost, accent: Color, modifier: Modifier = Modifier) {
    val url = post.playableAudioUrl
    if (url.isBlank()) return
    val key = post.idString.ifEmpty { post.id.toString() }
    val track = AudioTrack(
        key = key,
        url = url,
        title = post.audioTitle,
        artist = post.audioArtist,
        artUrl = post.audioArtUrl,
    )
    val isPlaying = AudioPlayer.current?.key == key && AudioPlayer.playing
    val save = rememberSaver()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                if (track.artUrl.isNotBlank()) {
                    AsyncImage(
                        model = track.artUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = accent,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { AudioPlayer.play(track) }) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = accent,
                )
            }
            IconButton(onClick = { save(url, false, true) }) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = "Save audio",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * The thin card above the navigation bar, shown while audio is playing and its
 * own post has scrolled out of sight.
 */
@Composable
fun MiniAudioCard(modifier: Modifier = Modifier) {
    val track = AudioPlayer.current ?: return
    if (!AudioPlayer.showMini) return
    val save = rememberSaver()

    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (track.artUrl.isNotBlank()) {
                AsyncImage(
                    model = track.artUrl,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { AudioPlayer.toggle() }, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (AudioPlayer.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (AudioPlayer.playing) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = { save(track.url, false, true) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = "Save audio",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = { AudioPlayer.stop() }, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Stop",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
