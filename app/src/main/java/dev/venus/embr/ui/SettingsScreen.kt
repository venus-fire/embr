package dev.venus.embr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.venus.embr.BuildConfig
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.CacheStore
import dev.venus.embr.data.ThemeCache
import kotlinx.coroutines.launch
import dev.venus.embr.data.Session

/**
 * Settings, kept honest: everything on this screen is real. There is no theme
 * picker yet, no notification switches and no cache controls beyond the one
 * button that clears what this process holds.
 */
@Composable
fun SettingsScreen(
    session: Session,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
    onOpenTheme: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SectionTitle("Account")
            SettingRow(label = "Signed in as", value = session.userName.ifBlank { "unknown" })
            SettingRow(label = "Blog", value = session.blogName.ifBlank { "unknown" })
            SettingRow(label = "Access", value = "Read and write")

            Spacer(Modifier.height(12.dp))
            SectionTitle("Appearance")
            Text(
                text = "Per-blog colors, Material You, and a custom palette",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenTheme() }
                    .padding(vertical = 10.dp),
            )

            Spacer(Modifier.height(12.dp))
            SectionTitle("Data")
            SettingRow(
                label = "Cached posts",
                value = run {
                    val posts = AppCache.dashboard.value.size + AppCache.timelines.values.sumOf { it.size }
                    val feeds = AppCache.timelines.size + 1
                    "$posts in $feeds ${if (feeds == 1) "feed" else "feeds"}"
                },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Clear cache",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        AppCache.clear()
                        ThemeCache.themes.clear()
                        scope.launch { CacheStore(context).clear() }
                    }
                    .padding(vertical = 10.dp),
            )

            Spacer(Modifier.height(12.dp))
            SectionTitle("About")
            SettingRow(label = "Version", value = BuildConfig.VERSION_NAME)
            SettingRow(label = "App id", value = BuildConfig.APPLICATION_ID)

            Spacer(Modifier.height(20.dp))
            Text(
                text = "Sign out",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSignOut() }
                    .padding(vertical = 10.dp),
            )
            Text(
                text = "Removes the saved token from this phone. Tumblr still lists Embr as an " +
                    "allowed app until you revoke it at tumblr.com/oauth/apps.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Column {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun SettingRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
