package dev.venus.ember

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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
import dev.venus.ember.data.CredentialStore
import dev.venus.ember.data.Session
import dev.venus.ember.data.TumblrApi
import dev.venus.ember.data.TumblrAuth
import dev.venus.ember.ui.AuthScreen
import dev.venus.ember.ui.SignInScreen
import dev.venus.ember.ui.TimelineScreen

/**
 * Ember's palette, solid colours only. Text and background come from here so
 * nothing draws at the platform default, which is a dark grey that vanishes on
 * a near-black surface.
 */
private val EmberColors = darkColorScheme(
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
            MaterialTheme(colorScheme = EmberColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    EmberRoot()
                }
            }
        }
    }
}

@Composable
private fun EmberRoot() {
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

        else -> TimelineScreen(
            api = api,
            blog = session?.blogName?.takeIf { it.isNotBlank() } ?: configuredBlog,
            signedInAs = session?.userName.orEmpty(),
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
            text = "Ember was built without Tumblr credentials",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
    }
}
