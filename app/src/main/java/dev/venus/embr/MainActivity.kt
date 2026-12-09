package dev.venus.embr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.CredentialStore
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrAuth
import dev.venus.embr.ui.AuthScreen
import dev.venus.embr.ui.DashboardScreen
import dev.venus.embr.ui.LocalOpenBlog
import dev.venus.embr.ui.SignInScreen
import dev.venus.embr.ui.TimelineScreen

/**
 * Embr's palette, solid colours only. Text and background come from here so
 * nothing draws at the platform default, which is a dark grey that vanishes on
 * a near-black surface.
 */
private val EmbrColors = darkColorScheme(
    primary = Color(0xFFFF5E1F),
    onPrimary = Color(0xFF1A0F08),
    background = Color(0xFF14141A),
    onBackground = Color(0xFFF2EBFF),
    surface = Color(0xFF14141A),
    onSurface = Color(0xFFF2EBFF),
    surfaceVariant = Color(0xFF1F1C28),
    onSurfaceVariant = Color(0xFFB9AECB),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = EmbrColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    EmbrRoot()
                }
            }
        }
    }
}

@Composable
private fun EmbrRoot() {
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

        else -> HomeScreen(
            api = api,
            session = session!!,
            fallbackBlog = configuredBlog,
        )
    }
}

private enum class HomeTab { Dashboard, Blog }

/**
 * Two feeds and a switch between them. The dashboard is what the user token
 * buys; the blog feed works with the consumer key alone, so it stays available
 * if the token is ever revoked.
 */
@Composable
private fun HomeScreen(api: TumblrApi, session: Session, fallbackBlog: String) {
    var tab by remember { mutableStateOf(HomeTab.Dashboard) }
    var viewingBlog by remember { mutableStateOf<String?>(null) }

    CompositionLocalProvider(
        LocalOpenBlog provides { name: String ->
            if (name.isNotBlank()) {
                viewingBlog = name
                tab = HomeTab.Blog
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HomeTab.entries.forEach { entry ->
                FilterChip(
                    selected = tab == entry,
                    onClick = { tab = entry },
                    label = { Text(entry.name) },
                )
            }
        }

        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val direction = if (forward) 1 else -1
                (slideInHorizontally { width -> direction * width / 5 } + fadeIn()) togetherWith
                    (slideOutHorizontally { width -> -direction * width / 5 } + fadeOut())
            },
            label = "home-tab",
        ) { current ->
            when (current) {
                HomeTab.Dashboard -> DashboardScreen(api = api, session = session)
                HomeTab.Blog -> TimelineScreen(
                    api = api,
                    session = session,
                    blog = viewingBlog ?: session.blogName.ifBlank { fallbackBlog },
                    signedInAs = session.userName,
                )
            }
        }
        }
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
