package dev.venus.embr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.ActivityWorker
import dev.venus.embr.data.CheckService
import dev.venus.embr.data.AppSettings
import dev.venus.embr.data.MessengerSession
import dev.venus.embr.data.Notify
import dev.venus.embr.data.CacheStore
import dev.venus.embr.data.ThemeCache
import dev.venus.embr.data.applyPersisted
import dev.venus.embr.data.snapshotCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import dev.venus.embr.data.CredentialStore
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrAuth
import dev.venus.embr.ui.AuthScreen
import dev.venus.embr.ui.EmbrTheme
import dev.venus.embr.ui.HomeScaffold
import dev.venus.embr.ui.SignInScreen

/**
 * Embr's palette, solid colors only. Text and background come from here so
 * nothing draws at the platform default, which is a dark grey that vanishes on
 * a near-black surface.
 */
class MainActivity : ComponentActivity() {

    /** Images another app shared into Embr, waiting for the composer to take them. */
    private val sharedImages = androidx.compose.runtime.mutableStateOf<List<android.net.Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the system bars and let the app place its own content, so
        // the keyboard shrinks the page instead of pushing the window up.
        enableEdgeToEdge()
        // A tap on an activity notification opens the thing it was about.
        readRoute(intent)
        sharedImages.value = readImages(intent)
        Notify.createChannels(this)
        ActivityWorker.sync(this)
        CheckService.sync(this)
        // Start the messenger page loading now, so the first visit to Messages is
        // not a cold page load. It needs the web session cookie, which only
        // exists after sign-in.
        if (CredentialStore(this).load() != null) {
            MessengerSession.obtain(this)
        }
        setContent {
            val settings = remember { AppSettings(applicationContext) }
            EmbrTheme(settings) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    EmbrRoot(
                        sharedImages = sharedImages.value,
                        onSharedImagesTaken = { sharedImages.value = emptyList() },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readRoute(intent)
        val incoming = readImages(intent)
        if (incoming.isNotEmpty()) sharedImages.value = incoming
    }

    /**
     * Images handed over by another app's share sheet.
     *
     * The grant that comes with EXTRA_STREAM lasts for this task only unless it is
     * taken as a persistable permission, and the upload happens later, after the
     * composer is filled in, so the permission is taken here and the URI is kept.
     */
    private fun readImages(intent: android.content.Intent?): List<android.net.Uri> {
        if (intent == null) return emptyList()
        val uris = when (intent.action) {
            android.content.Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val one = intent.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)
                listOfNotNull(one)
            }

            android.content.Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val many = intent.getParcelableArrayListExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)
                many.orEmpty()
            }

            else -> emptyList()
        }
        android.util.Log.i("Embr", "share received: " + uris.size + " image(s) for " + intent.action)
        return uris.filter { uri ->
            uri.scheme == "content" || uri.scheme == "file"
        }.onEach { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }

    private fun readRoute(intent: android.content.Intent?) {
        val route = intent?.getStringExtra(EXTRA_ROUTE) ?: return
        // The activity is exported, so this string can come from another app.
        // Anything but the route shape this app writes is dropped.
        val blog = route.split(':').getOrNull(1).orEmpty()
        if (blog.isNotEmpty() && !blog.matches(Regex("^[A-Za-z0-9-]+$"))) {
            android.util.Log.w("Embr", "route refused: bad blog name")
            return
        }
        Notify.Route.send(route)
    }

    companion object {
        const val EXTRA_ROUTE = "dev.venus.embr.ROUTE"
    }
}

@Composable
private fun EmbrRoot(
    sharedImages: List<android.net.Uri> = emptyList(),
    onSharedImagesTaken: () -> Unit = {},
) {
    val apiKey = BuildConfig.TUMBLR_CONSUMER_KEY
    val consumerSecret = BuildConfig.TUMBLR_CONSUMER_SECRET
    val configuredBlog = BuildConfig.TUMBLR_BLOG
    val callback = BuildConfig.TUMBLR_CALLBACK

    if (apiKey.isBlank() || consumerSecret.isBlank()) {
        Placeholder()
        return
    }

    val context = LocalContext.current
    val store = remember { CredentialStore(context) }
    var session by remember { mutableStateOf(store.load()) }
    var signingIn by remember { mutableStateOf(false) }

    val api = remember(apiKey, consumerSecret) { TumblrApi(apiKey, consumerSecret) }

    // Feeds and blog themes are written to disk, so a cold start shows the last
    // snapshot instead of an empty screen and a burst of requests.
    val cacheStore = remember(context) { CacheStore(context) }
    var cacheLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        cacheStore.load()?.let { applyPersisted(it) }
        cacheLoaded = true
    }
    LaunchedEffect(cacheLoaded) {
        if (!cacheLoaded) return@LaunchedEffect
        snapshotFlow {
            listOf(
                AppCache.dashboard.value.hashCode(),
                AppCache.timelines.hashCode(),
                AppCache.activity.value.hashCode(),
                AppCache.likes.value.hashCode(),
                AppCache.following.value.hashCode(),
                ThemeCache.themes.hashCode(),
                // Likes and reblogs live in their own index, which was missing
                // from this list: a like changed nothing else, so nothing wrote
                // the snapshot and the heart was hollow after a restart.
                dev.venus.embr.data.InteractionIndex.liked.hashCode(),
                dev.venus.embr.data.InteractionIndex.rebloggedTo.hashCode(),
                dev.venus.embr.data.AppCache.positions.hashCode(),
            )
        }
            .collectLatest {
                delay(1500)
                cacheStore.save(snapshotCache())
            }
    }

    // Positions are written back as soon as the reader stops dragging, so a kill
    // right after scrolling does not lose the place. The 150 ms is only there to
    // collapse a burst of frames into one write.
    LaunchedEffect(cacheLoaded) {
        if (!cacheLoaded) return@LaunchedEffect
        snapshotFlow { AppCache.positions.hashCode() }
            .collectLatest {
                delay(150)
                cacheStore.save(snapshotCache())
            }
    }

    when {
        signingIn -> AuthScreen(
            auth = remember { TumblrAuth(apiKey, consumerSecret, callback) },
            api = api,
            callbackPrefix = callback,
            onAuthorized = { newSession ->
                store.save(newSession)
                session = newSession
                signingIn = false
            },
            onCancel = { signingIn = false },
        )

        session == null -> SignInScreen(onSignIn = { signingIn = true })

        // The shell has to wait for the saved snapshot. Composed before it, the
        // feeds start empty, fetch a first page, and read a scroll position that
        // has not been loaded yet, which is why a cold start landed at the top.
        !cacheLoaded -> Box(Modifier.fillMaxSize())

        else -> HomeScaffold(
            api = api,
            session = session!!,
            fallbackBlog = configuredBlog,
            sharedImages = sharedImages,
            onSharedImagesTaken = onSharedImagesTaken,
            onSignOut = {
                store.clear()
                // The OAuth token is not the only credential on the phone: the
                // consent WebView leaves a tumblr.com session behind, which is what
                // the Messages tab and the unread check use.
                runCatching {
                    android.webkit.CookieManager.getInstance().removeAllCookies(null)
                    android.webkit.CookieManager.getInstance().flush()
                }
                dev.venus.embr.data.MessengerSession.reset()
                dev.venus.embr.data.AppCache.clear()
                java.io.File(context.filesDir, "embr-cache.json").delete()
                session = null
                signingIn = false
            },
        )
    }
}

/** Shown only when the build has no credentials, which should never ship. */
@Composable
private fun Placeholder() {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Embr was built without Tumblr credentials",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
    }
}
