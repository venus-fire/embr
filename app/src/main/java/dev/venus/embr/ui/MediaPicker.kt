package dev.venus.embr.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * The media strip on the composer.
 *
 * Uses the system photo picker, so no storage permission is needed on any
 * version. Selected pictures can be dragged sideways to change their order,
 * which is the order Tumblr shows them in, and each one can be removed.
 */
@Composable
fun MediaStrip(
    uris: List<Uri>,
    onChange: (List<Uri>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { picked ->
        if (picked.isNotEmpty()) onChange((uris + picked).distinct().take(10))
    }
    val cell = 84.dp
    val density = LocalDensity.current

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        uris.forEachIndexed { index, uri ->
            var dragX by remember(uri) { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .size(cell)
                    .graphicsLayer { translationX = dragX }
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(uri, uris) {
                        val cellPx = with(density) { (cell + 8.dp).toPx() }
                        detectDragGesturesAfterLongPress(
                            onDrag = { change, amount ->
                                change.consume()
                                dragX += amount.x
                                if (dragX > cellPx / 2 && index < uris.lastIndex) {
                                    onChange(uris.toMutableList().apply {
                                        val moved = removeAt(index)
                                        add(index + 1, moved)
                                    })
                                    dragX = 0f
                                } else if (dragX < -cellPx / 2 && index > 0) {
                                    onChange(uris.toMutableList().apply {
                                        val moved = removeAt(index)
                                        add(index - 1, moved)
                                    })
                                    dragX = 0f
                                }
                            },
                            onDragEnd = { dragX = 0f },
                            onDragCancel = { dragX = 0f },
                        )
                    },
            ) {
                AsyncImage(
                    model = uri,
                    contentDescription = "Selected picture ${index + 1}",
                    modifier = Modifier.size(cell),
                    contentScale = ContentScale.Crop,
                )
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 4.dp),
                )
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Remove",
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(18.dp)
                        .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(9.dp))
                        .clickable { onChange(uris - uri) },
                )
            }
        }

        if (uris.size < 10) {
            TextButton(
                onClick = {
                    launcher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add pictures")
                Text("Add", modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
    if (uris.size > 1) {
        Text(
            text = "Hold a picture and drag sideways to reorder. The numbers are the order Tumblr will show.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Reads a picture and returns it as JPEG bytes, resized to a sane upload size. */
suspend fun readImageForUpload(context: Context, uri: Uri): ByteArray =
    withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw java.io.IOException("could not read the picture")
        val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw java.io.IOException("that file is not an image")
        val maxSide = 2048
        val scale = minOf(
            1f,
            maxSide.toFloat() / maxOf(original.width, original.height).toFloat(),
        )
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                original,
                (original.width * scale).roundToInt().coerceAtLeast(1),
                (original.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } else {
            original
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        out.toByteArray()
    }

@Suppress("unused")
private val stripHeight = 84.dp
