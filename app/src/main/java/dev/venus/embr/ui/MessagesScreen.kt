package dev.venus.embr.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Direct messages.
 *
 * Tumblr exposes no messaging endpoint in the v2 API, and the web client's
 * messaging API needs a logged-in browser session rather than an OAuth token.
 * Shipping the session cookie inside the app would hand full account control to
 * anyone who unpacks the APK, so this screen loads Tumblr's own web messenger in
 * a WebView instead. It is the real conversation view, with its real features,
 * and the cost is a second sign-in inside this screen.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MessagesScreen(modifier: Modifier = Modifier) {
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }

    Column(modifier.fillMaxSize()) {
        Text(
            text = "Messages",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp),
        )

        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = true),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            // A new attempt clears the previous failure.
                            failed = false
                            loading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loading = false
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?,
                            error: android.webkit.WebResourceError?,
                        ) {
                            // Only the page itself counts. A blocked font, image or
                            // tracker request fails constantly on a phone and used
                            // to raise this warning over a messenger that had loaded.
                            if (request?.isForMainFrame == true) {
                                failed = true
                                loading = false
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?,
                            response: android.webkit.WebResourceResponse?,
                        ) {
                            if (request?.isForMainFrame == true && (response?.statusCode ?: 0) >= 400) {
                                failed = true
                                loading = false
                            }
                        }
                    }
                    loadUrl("https://www.tumblr.com/messaging")
                    webView = this
                }
            },
            update = { view -> webView = view },
        )

        if (failed) {
            Text(
                text = "The messenger did not load. Check the connection and try again.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
