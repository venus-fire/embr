package dev.venus.ember.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.venus.ember.data.RequestToken
import dev.venus.ember.data.Session
import dev.venus.ember.data.TumblrApi
import dev.venus.ember.data.TumblrAuth
import kotlinx.coroutines.launch

private sealed interface AuthStage {
    data object Requesting : AuthStage
    data class Authorizing(val url: String) : AuthStage
    data object Exchanging : AuthStage
    data class Failed(val message: String) : AuthStage
}

/** The signed-out screen: one button, and a plain statement of what it will do. */
@Composable
fun SignInScreen(onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Ember",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Signing in lets Ember read your dashboard and act as your blog. " +
                "Tumblr handles the login itself, inside this screen.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onSignIn) { Text("Sign in with Tumblr") }
    }
}

/**
 * Legs two and three. The authorize page runs inside a WebView so the redirect
 * to the registered callback can be intercepted before it is ever fetched: the
 * verifier only exists in that URL, and nothing has to be served at the
 * callback address. A Custom Tab would keep the password out of the app's
 * process but cannot be intercepted without a server hop, so this is the plain
 * trade: the app sees what is typed here.
 */
@Composable
fun AuthScreen(
    auth: TumblrAuth,
    api: TumblrApi,
    callbackPrefix: String,
    onAuthorized: (Session) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var stage by remember { mutableStateOf<AuthStage>(AuthStage.Requesting) }
    var request by remember { mutableStateOf<RequestToken?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        stage = try {
            val issued = auth.requestToken()
            request = issued
            AuthStage.Authorizing(issued.authorizeUrl)
        } catch (error: Exception) {
            AuthStage.Failed(error.message ?: "could not start sign-in")
        }
    }

    fun exchange(verifier: String) {
        val issued = request ?: return
        stage = AuthStage.Exchanging
        scope.launch {
            stage = try {
                val token = auth.accessToken(issued, verifier)
                val provisional = Session(token = token.token, tokenSecret = token.tokenSecret)
                val user = api.userInfo(provisional)
                onAuthorized(
                    provisional.copy(
                        userName = user.name,
                        blogName = user.primaryBlog?.name.orEmpty(),
                    ),
                )
                AuthStage.Exchanging
            } catch (error: Exception) {
                AuthStage.Failed(error.message ?: "could not finish sign-in")
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        when (val current = stage) {
            is AuthStage.Authorizing -> AuthorizeWebView(
                url = current.url,
                callbackPrefix = callbackPrefix,
                onCallback = { url ->
                    val verifier = Uri.parse(url).getQueryParameter("oauth_verifier")
                    if (verifier.isNullOrBlank()) {
                        stage = AuthStage.Failed("Tumblr returned no verifier: $url")
                    } else {
                        exchange(verifier)
                    }
                },
            )

            is AuthStage.Failed -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Sign-in did not finish",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onCancel) { Text("Back") }
            }

            AuthStage.Requesting, AuthStage.Exchanging -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (stage is AuthStage.Exchanging) "Finishing sign-in" else "Contacting Tumblr",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (stage is AuthStage.Authorizing) {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) { Text("Cancel") }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AuthorizeWebView(
    url: String,
    callbackPrefix: String,
    onCallback: (String) -> Unit,
) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val target = request.url.toString()
                        if (target.startsWith(callbackPrefix)) {
                            onCallback(target)
                            return true
                        }
                        return false
                    }
                }
                loadUrl(url)
            }
        },
        update = { view ->
            if (view.url != url) view.loadUrl(url)
        },
    )
}
