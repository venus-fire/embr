package dev.venus.embr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (UpdateState.installing) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(20.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Downloading",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Button(onClick = {
                        scope.launch { UpdateState.downloadAndInstall(context) }
                    }) {
                        Text("Install")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { UpdateState.skip(settings) }) {
                    Text("Skip this one")
                }
                TextButton(onClick = { UpdateState.stopAsking(settings) }) {
                    Text("Stop updates")
                }
            }
        }
    }
}

/** A short message that sits above the navigation bar and fades on its own. */
@Composable
fun TransientNotice(modifier: Modifier = Modifier) {
    val message = dev.venus.embr.data.Notices.message ?: return
    androidx.compose.runtime.LaunchedEffect(message) {
        kotlinx.coroutines.delay(2600)
        dev.venus.embr.data.Notices.clear()
    }
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
