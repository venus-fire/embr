package dev.venus.embr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.venus.embr.BuildConfig
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.CacheStore
import dev.venus.embr.data.ThemeCache
import kotlin.math.roundToInt
import dev.venus.embr.data.AppSettings
import dev.venus.embr.data.UpdateState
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

        // Changing the font scale re-measures every row, and the pixel offset then
        // points at different content, which read as the page jumping. Keep the
        // same proportional place in the page across the change.
        val settings = LocalSettings.current
        val scroll = rememberScrollState()
        var pendingAnchor by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(settings?.fontScale) {
            val ratio = pendingAnchor ?: return@LaunchedEffect
            scroll.scrollTo((ratio * scroll.maxValue).toInt())
            pendingAnchor = null
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SectionTitle("Account")
            SettingRow(label = "Signed in as", value = session.userName.ifBlank { "unknown" })
            SettingRow(label = "Blog", value = session.blogName.ifBlank { "unknown" })
            SettingRow(label = "Access", value = "Read and write")

            SectionTitle("Appearance")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenTheme() }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Theme",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Per-blog colors, Material You, and a custom palette",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionTitle("Notifications")
            if (settings != null) {
                var enabled by remember { mutableStateOf(settings.backgroundChecks) }
                val permission = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    enabled = granted
                    settings.backgroundChecks = granted
                    dev.venus.embr.data.ActivityWorker.sync(context)
                    dev.venus.embr.data.CheckService.sync(context)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Background checks",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Checks your activity feed and your messages on a timer, and notifies "
                                + "you when something new arrives.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { wanted ->
                            val needsPermission = wanted &&
                                android.os.Build.VERSION.SDK_INT >= 33 &&
                                androidx.core.content.ContextCompat.checkSelfPermission(
                                    context,
                                    android.Manifest.permission.POST_NOTIFICATIONS,
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                            if (needsPermission) {
                                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                enabled = wanted
                                settings.backgroundChecks = wanted
                                dev.venus.embr.data.ActivityWorker.sync(context)
                                dev.venus.embr.data.CheckService.sync(context)
                            }
                        },
                    )
                }
                // Faster than fifteen minutes needs a foreground service, and a
                // service needs an ongoing notification. That is the trade, so the
                // switch says it plainly.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Continuous checks",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Keeps a permanent notification in the shade so Android " +
                                "lets the app check as often as once a minute.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.continuousChecks,
                        onCheckedChange = { wanted ->
                            settings.continuousChecks = wanted
                            if (!wanted && settings.checkIntervalMinutes < 15) {
                                settings.checkIntervalMinutes = 15
                            }
                            dev.venus.embr.data.CheckService.sync(context)
                            dev.venus.embr.data.ActivityWorker.sync(context)
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Start checks after a reboot",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "A restart ends the timer and the background service. " +
                                "With this on, both start again without opening Embr first.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.startAtBoot,
                        onCheckedChange = { wanted ->
                            settings.startAtBoot = wanted
                            dev.venus.embr.data.CheckService.sync(context)
                            dev.venus.embr.data.ActivityWorker.sync(context)
                        },
                        enabled = settings.backgroundChecks,
                    )
                }

                Text(
                    text = "Check every",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 10.dp),
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val choices = if (settings.continuousChecks) {
                        listOf(1, 5, 15, 30, 60)
                    } else {
                        listOf(15, 30, 60, 120)
                    }
                    choices.forEach { minutes ->
                        FilterChip(
                            selected = settings.checkIntervalMinutes == minutes,
                            onClick = {
                                settings.checkIntervalMinutes = minutes
                                dev.venus.embr.data.CheckService.sync(context)
                                dev.venus.embr.data.ActivityWorker.sync(context)
                            },
                            label = { Text("$minutes min") },
                        )
                    }
                }
                val power = context.getSystemService(android.os.PowerManager::class.java)
                var ignoring by remember {
                    mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName))
                }
                // Refresh when the screen comes back from the system dialog.
                val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
                androidx.compose.runtime.DisposableEffect(lifecycle) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            ignoring = power.isIgnoringBatteryOptimizations(context.packageName)
                        }
                    }
                    lifecycle.lifecycle.addObserver(observer)
                    onDispose { lifecycle.lifecycle.removeObserver(observer) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (ignoring) {
                                "Battery checks are unrestricted"
                            } else {
                                "Battery optimisation is on"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = if (ignoring) {
                                "Android will not delay the background check for battery."
                            } else {
                                "Android can delay or skip the check to save power. " +
                                    "Allowing it to run without that limit keeps " +
                                    "notifications timely."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!ignoring) {
                        TextButton(
                            onClick = {
                                val intent = android.content.Intent(
                                    android.provider.Settings
                                        .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    android.net.Uri.parse("package:" + context.packageName),
                                )
                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        // Some builds refuse the direct request and
                                        // only offer the settings list.
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(
                                                    android.provider.Settings
                                                        .ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                                                ),
                                            )
                                        }
                                    }
                            },
                        ) { Text("Allow") }
                    }
                }
                var probeResult by remember { mutableStateOf<String?>(null) }
                var probing by remember { mutableStateOf(false) }
                TextButton(
                    enabled = !probing,
                    onClick = {
                        probing = true
                        scope.launch {
                            val (count, report) = kotlinx.coroutines.withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) {
                                val blogName = dev.venus.embr.data.CredentialStore(context)
                                    .load()?.blogName.orEmpty()
                                val c = dev.venus.embr.data.HeadlessMessenger
                                    .unreadCount(context, blogName)
                                val r = if (c == null) {
                                    dev.venus.embr.data.HeadlessMessenger
                                        .diagnose(context, blogName)
                                } else {
                                    ""
                                }
                                c to r
                            }
                            probeResult = when {
                                count != null -> "The messenger reports $count unread."
                                else -> "No count. $report"
                            }
                            probing = false
                        }
                    },
                ) { Text(if (probing) "Checking the messenger" else "Check messages now") }
                val probe = probeResult
                if (probe != null) {
                    Text(
                        text = probe,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "Android will not run a background job more often than every fifteen "
                        + "minutes. The permanent notification is what lets the app check more "
                        + "often. Unread messages come from the Messages tab's own page, so that "
                        + "tab has to be signed in.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "Background checks wake the phone to reach Tumblr. A check every " +
                    "minute costs noticeably more battery than every hour, and continuous " +
                    "checks keep a service running the whole time. Turn them off if the " +
                    "battery matters more than the notifications.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )

            SectionTitle("Filtered tags")
            if (settings != null) {
                var newTag by remember { mutableStateOf("") }
                val blocked = settings.blockedTags
                Text(
                    text = "Posts carrying any of these tags are hidden from every feed, " +
                        "the dashboard, my blog and search results. Type a tag and press add.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (newTag.isEmpty()) {
                            Text(
                                text = "Add a tag to hide",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = newTag,
                            onValueChange = { newTag = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(
                                MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            settings.addBlockedTag(newTag)
                            newTag = ""
                        },
                        enabled = newTag.isNotBlank(),
                    ) { Text("Add") }
                }
                if (blocked.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        blocked.sorted().forEach { tag ->
                            Text(
                                text = "#" + tag + "   x",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { settings.removeBlockedTag(tag) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            SectionTitle("Text size")
            if (settings != null) {
                Text(
                    text = "Scales every piece of text in the app.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        "Small" to 0.85f,
                        "Default" to 1f,
                        "Large" to 1.15f,
                        "Larger" to 1.3f,
                    ).forEach { (label, scale) ->
                        FilterChip(
                            selected = kotlin.math.abs(settings.fontScale - scale) < 0.01f,
                            onClick = {
                                pendingAnchor = if (scroll.maxValue > 0) {
                                    scroll.value.toFloat() / scroll.maxValue
                                } else {
                                    0f
                                }
                                settings.fontScale = scale
                            },
                            label = {
                                // One line each, sharing the width. Wrapped text
                                // squeezed "Larger" into a one letter column.
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            SectionTitle("Accessibility")
            if (settings != null) {
                // Remembered in settings, so the slider keeps its place while
                // this screen is open.
                var doubleTapWindow by remember { mutableStateOf(settings.doubleTapWindowMs) }
                Text(
                    text = "Double tap to like",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Two taps within $doubleTapWindow ms count as a double tap. A " +
                        "longer window is easier on the hands, but a single tap takes that " +
                        "long to open a post.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.Slider(
                    value = doubleTapWindow.toFloat(),
                    onValueChange = { value ->
                        doubleTapWindow = value.roundToInt()
                        settings.doubleTapWindowMs = doubleTapWindow
                    },
                    valueRange = AppSettings.MIN_DOUBLE_TAP_MS.toFloat()..
                        AppSettings.MAX_DOUBLE_TAP_MS.toFloat(),
                    steps = 14,
                )
            }

            SectionTitle("Updates")
            if (settings != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Check for updates",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Looks for a newer release on GitHub at launch and when you pull the dashboard.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.updatesEnabled,
                        onCheckedChange = { settings.updatesEnabled = it },
                    )
                }
                var checkResult by remember { mutableStateOf<String?>(null) }
                Text(
                    text = if (UpdateState.checking) "Checking" else "Check now",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch {
                                UpdateState.check(settings, BuildConfig.VERSION_NAME)
                                checkResult = UpdateState.release?.let {
                                    "Version ${it.version} is available."
                                } ?: "You are on the newest version."
                            }
                        }
                        .padding(vertical = 10.dp),
                )
                val result = checkResult ?: UpdateState.release?.let {
                    "Version ${it.version} is available."
                }
                if (result != null) {
                    Text(
                        text = result,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // A check that found something offers the install right here,
                // instead of sending you back to the dashboard to find the card.
                val available = UpdateState.release
                if (available != null) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !UpdateState.installing,
                        onClick = {
                            scope.launch { UpdateState.downloadAndInstall(context) }
                        },
                    ) {
                        Text(
                            if (UpdateState.installing) {
                                "Downloading"
                            } else {
                                "Install ${available.version}"
                            },
                        )
                    }
                    if (UpdateState.installing) {
                        Spacer(Modifier.height(10.dp))
                        if (UpdateState.progress >= 0f) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { UpdateState.progress },
                                modifier = Modifier.fillMaxWidth().height(8.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                            )
                        } else {
                            // No content length from the server: show motion
                            // rather than a bar stuck at zero.
                            androidx.compose.material3.LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(8.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (UpdateState.progress >= 0f) {
                                "${(UpdateState.progress * 100).toInt()}% downloaded"
                            } else {
                                "Downloading"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val failure = UpdateState.message
                    if (failure != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = failure,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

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

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Picture cache limit",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                text = "Pictures you have already seen are kept on the phone. Once the " +
                    "cache passes this size, the ones used least recently are deleted. " +
                    "Zero keeps everything.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(0, 100, 250, 500, 1000).forEach { mb ->
                    FilterChip(
                        selected = settings?.cacheLimitMb == mb,
                        onClick = {
                            val live = settings ?: return@FilterChip
                            live.cacheLimitMb = mb
                            dev.venus.embr.data.ImageCache.apply(context)
                        },
                        label = { Text(if (mb == 0) "No limit" else "$mb MB") },
                    )
                }
            }
            SettingRow(
                label = "Pictures on disk",
                value = run {
                    val dir = java.io.File(context.filesDir, "image-cache")
                    val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                    when {
                        bytes > 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
                        else -> "${bytes / 1024} KB"
                    }
                },
            )

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Forget posts I have seen",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        AppCache.seenPosts.clear()
                        AppCache.seenVersion.value += 1
                        dev.venus.embr.data.CacheWriter.saveNow()
                    }
                    .padding(vertical = 10.dp),
            )
            Text(
                text = "The dashboard hides posts it has already shown when the eye " +
                    "button is on. This clears that history, so every post comes back.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionTitle("Feed order")
            Text(
                text = "There is no setting for feed order because Tumblr does not offer one. " +
                    "The dashboard endpoint returns posts in Tumblr's own order, which is " +
                    "ranked, not strictly newest first, and it accepts no sort " +
                    "parameter. Sorting in the app would only reorder the twenty posts already " +
                    "fetched, so the feed would look chronological inside each page while the " +
                    "pages themselves stayed ranked. That reads as broken, so it is not offered.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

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
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 3.dp, height = 16.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        Spacer(Modifier.height(6.dp))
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
