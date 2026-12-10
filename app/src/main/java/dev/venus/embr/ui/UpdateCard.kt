package dev.venus.embr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.AppSettings
import dev.venus.embr.data.UpdateState
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * The update card. It sits at the top of the dashboard and is part of the list,
 * so it scrolls away like any other post and never blocks the screen the way a
 * dialog would. Two ways out besides installing: skip this version, or stop the
 * app asking about updates at all.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateCard(
    settings: AppSettings,
    currentVersion: String,
    modifier: Modifier = Modifier,
) {
    val release = UpdateState.release ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = "Embr ${release.version} is out",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "You are on $currentVersion. Installing keeps your account and settings.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val message = UpdateState.message
            if (message != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(10.dp))
            if (UpdateState.installing) {
                // One line of status, a bar with a visible track, then the two
                // text buttons. It used to share a wrapping row with the Install
                // button and the bar ended up squeezed beside it.
                val percent = if (UpdateState.progress >= 0f) {
                    (UpdateState.progress * 100).toInt()
                } else {
                    null
                }
                Text(
                    text = if (percent != null) "Downloading $percent%" else "Downloading",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                if (percent != null) {
                    LinearProgressIndicator(
                        progress = { UpdateState.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { UpdateState.skip(settings) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("Skip this one", maxLines = 1) }
                    TextButton(
                        onClick = { UpdateState.stopAsking(settings) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("Stop updates", maxLines = 1) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch { UpdateState.downloadAndInstall(context) }
                    }) { Text("Install") }
                    TextButton(
                        onClick = { UpdateState.skip(settings) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("Skip this one", maxLines = 1) }
                    TextButton(
                        onClick = { UpdateState.stopAsking(settings) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("Stop updates", maxLines = 1) }
                }
            }
        }
    }
}

/**
 * The confirmation that a reblog landed. It appears just under the button that
 * sent it and fades on its own, so it reads as feedback about that card rather
 * than a global banner.
 */
@Composable
fun TransientNotice(modifier: Modifier = Modifier) {
    val message = dev.venus.embr.data.Notices.message ?: return
    androidx.compose.runtime.LaunchedEffect(message) {
        kotlinx.coroutines.delay(2400)
        dev.venus.embr.data.Notices.clear()
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val widthPx = with(density) { 210.dp.toPx() }
    val x = (dev.venus.embr.data.Notices.anchorX - widthPx / 2f).coerceAtLeast(8f)
    // Keep it on screen and clear of the navigation bar.
    val screenHeightPx = with(density) { screen.screenHeightDp.dp.toPx() }
    val maxY = screenHeightPx - with(density) { 150.dp.toPx() }
    val y = dev.venus.embr.data.Notices.anchorY.coerceIn(8f, maxY)

    // Anchor coordinates are window coordinates; this card is nested, so its own
    // window origin comes back off them, the same way the reblog picker does.
    var origin by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    }

    Card(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                origin = coordinates.localToWindow(androidx.compose.ui.geometry.Offset.Zero)
            }
            .offset {
                androidx.compose.ui.unit.IntOffset(
                    (x - origin.x).toInt(),
                    (y - origin.y).toInt(),
                )
            }
            .width(210.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
