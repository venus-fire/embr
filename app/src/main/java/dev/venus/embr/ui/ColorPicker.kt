package dev.venus.embr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import android.graphics.Color as AndroidColor

/**
 * A saturation/brightness square, a hue slider and a hex field, which is the
 * whole of what picking a color needs. The square is drawn as two gradients
 * rather than a bitmap, so there is no image decode and no allocation per frame.
 */
@Composable
fun ColorPickerDialog(
    title: String,
    initial: Color,
    onDismiss: () -> Unit,
    onConfirm: (Color) -> Unit,
) {
    val startHsv = remember(initial) { hsvOf(initial) }
    var hue by remember { mutableStateOf(startHsv[0]) }
    var sat by remember { mutableStateOf(startHsv[1]) }
    var value by remember { mutableStateOf(startHsv[2]) }
    var hexText by remember { mutableStateOf(hexOf(initial)) }
    var squareSize by remember { mutableStateOf(IntSize.Zero) }

    val current = colorOf(hue, sat, value)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = {
            TextButton(onClick = { onConfirm(current) }) { Text("Use color") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.hsv(hue, 1f, 1f))
                        .background(
                            Brush.horizontalGradient(listOf(Color.White, Color.Transparent))
                        )
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
                        )
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val position = event.changes.firstOrNull()?.position
                                        ?: continue
                                    squareSize.let { size ->
                                        if (size.width > 0 && size.height > 0) {
                                            sat = (position.x / size.width).coerceIn(0f, 1f)
                                            value = 1f - (position.y / size.height).coerceIn(0f, 1f)
                                            hexText = hexOf(colorOf(hue, sat, value))
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        },
                ) {
                    // The marker is a white ring with a dark inner ring, so it
                    // stays visible at both the white and the black corners.
                    Canvas(Modifier.matchParentSize()) {
                        val x = sat * size.width
                        val y = (1f - value) * size.height
                        drawCircle(
                            color = Color.Black,
                            radius = 9.dp.toPx(),
                            center = Offset(x, y),
                            style = Stroke(width = 3.dp.toPx()),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 7.dp.toPx(),
                            center = Offset(x, y),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(current)
                            .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text = hexOf(current),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text("Hue", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        hexText = hexOf(colorOf(hue, sat, value))
                    },
                    valueRange = 0f..360f,
                )

                Text("Brightness", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = value,
                    onValueChange = {
                        value = it
                        hexText = hexOf(colorOf(hue, sat, value))
                    },
                )

                Text("Saturation", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = sat,
                    onValueChange = {
                        sat = it
                        hexText = hexOf(colorOf(hue, sat, value))
                    },
                )

                OutlinedTextField(
                    value = hexText,
                    onValueChange = { typed ->
                        val cleaned = "#" + typed.removePrefix("#")
                            .filter { it.isLetterOrDigit() }
                            .take(6)
                            .uppercase()
                        hexText = cleaned
                        parseHex(cleaned)?.let { parsed ->
                            val hsv = hsvOf(parsed)
                            hue = hsv[0]
                            sat = hsv[1]
                            value = hsv[2]
                        }
                    },
                    label = { Text("Hex") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Use six hex digits and no alpha channel. Embr draws solid colors only.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

internal fun hexOf(color: Color): String =
    String.format("#%06X", (argbOfColor(color)) and 0xFFFFFF)

internal fun argbOfColor(color: Color): Int =
    AndroidColor.argb(
        (color.alpha * 255f).toInt(),
        (color.red * 255f).toInt(),
        (color.green * 255f).toInt(),
        (color.blue * 255f).toInt(),
    )

internal fun parseHex(input: String): Color? {
    val hex = input.trim().removePrefix("#")
    val expanded = when (hex.length) {
        3 -> hex.map { "$it$it" }.joinToString("")
        6 -> hex
        else -> return null
    }
    val number = expanded.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or number)
}

private fun hsvOf(color: Color): FloatArray {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(argbOfColor(color), hsv)
    return hsv
}

private fun colorOf(hue: Float, sat: Float, value: Float): Color =
    Color(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
