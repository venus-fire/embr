package dev.venus.embr.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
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
import dev.venus.embr.data.RequestToken
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import dev.venus.embr.data.TumblrAuth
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
            text = "Embr",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Signing in lets Embr read your dashboard and act as your blog. The login " +
                "form belongs to Tumblr, and your password never reaches Embr.",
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
                        stage = AuthStage.Failed("Tumblr did not send the sign-in result back. Try again.")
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

/**
 * The WebView in this app reports a zero-height visual viewport to CSS, so
 * `100vh` resolves to 0 and Tumblr's authorize card collapses to nothing while
 * its text still sits in the DOM. This replaces the two rules that depend on
 * that unit. It runs on every finished page and does nothing twice.
 */
private const val LAYOUT_FIX =
    "(function(){" +
        "if(window.__embrLayoutFix){return;}" +
        "window.__embrLayoutFix=1;" +
        "var s=document.createElement('style');" +
        "s.textContent='.basic_message_container{height:auto !important;position:static !important;overflow:visible !important}'+" +
        "'html,body{height:auto !important;min-height:100% !important}';" +
        "document.head.appendChild(s);" +
        "})()"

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
                // Tumblr's page is a React app that serves a blank shell to the
                // stock WebView user agent. Removing the WebView-only tokens is
                // the standard compatibility fix; it is the same Chromium
                // underneath, not a spoof of a different browser.
                settings.userAgentString = settings.userAgentString
                    .replace("; wv", "")
                    .replace("Version/4.0 ", "")
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                // Tumblr's authorize page ships a mobile viewport meta and lays
                // itself out from it. Without these two the WebView ignores the
                // meta, computes every container at zero height and paints an
                // empty navy page even though the consent text is in the DOM.
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true

                // A Compose AndroidView is created at zero size, and a WebView
                // that loads at 0x0 resolves viewport units against a zero
                // visual viewport: 100vh stays 0 forever, Tumblr's authorize
                // page collapses to nothing and paints one navy rectangle. So
                // wait for the first real layout and only then navigate.
                viewTreeObserver.addOnGlobalLayoutListener(
                    object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                        override fun onGlobalLayout() {
                            if (width > 0 && height > 0) {
                                viewTreeObserver.removeOnGlobalLayoutListener(this)
                                loadUrl(url)
                            }
                        }
                    },
                )

                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                        Log.d("EmbrWeb", "console @${message.lineNumber()}")
                        return true
                    }
                }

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

                    override fun onPageFinished(view: WebView, url: String) {
                        Log.d("EmbrWeb", "finished ${android.net.Uri.parse(url).host}")
                        // This WebView reports a zero-height visual viewport to
                        // CSS, so 100vh resolves to 0 and Tumblr's authorize card
                        // collapses. The override replaces the two rules that
                        // depend on it and leaves everything else alone.
                        view.evaluateJavascript(LAYOUT_FIX, null)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        Log.d(
                            "EmbrWeb",
                            "error ${error.errorCode} ${android.net.Uri.parse(request.url.toString()).host}",
                        )
                    }
                }
            }
        },
        update = { view ->
            // Only navigate from here once the view has real dimensions, for the
            // same viewport-unit reason as the layout listener above.
            if (view.width > 0 && view.height > 0 && view.url != url) view.loadUrl(url)
        },
    )
}
