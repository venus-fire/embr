package dev.venus.embr.data

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The messenger's WebView, kept for as long as the app is running.
 *
 * Leaving the Messages tab used to dispose the WebView with the rest of the
 * screen, so coming back rebuilt it from scratch: the page reloaded, the
 * conversation you were reading was gone, and the web sign-in started over.
 * One instance now survives tab switches, and the screen re-attaches it.
 */
object MessengerSession {
    private var instance: WebView? = null

    /** Mirrors of the page state, so returning to the tab does not flash a spinner. */
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set

    /**
     * The blog whose page the messenger is showing, if it has wandered off the
     * conversation list onto a blog. Tapping a Tumblr avatar in a message lands
     * here, and the app can then offer its own view of that blog.
     */
    var currentBlog by mutableStateOf<String?>(null)
        private set

    private fun noteUrl(url: String?) {
        val path = url?.substringAfter("tumblr.com", "")?.trim('/') ?: return
        val first = path.substringBefore('/').substringBefore('?')
        currentBlog = if (first.isBlank() || first in NON_BLOG_PATHS) null else first
    }

    /** Back to the conversation list, for the Messages tab button. */
    fun returnToMessaging() {
        currentBlog = null
        instance?.let { web ->
            if (!web.url.orEmpty().contains("/messaging")) {
                web.loadUrl("https://www.tumblr.com/messaging")
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    /** Drops the page and its session, used when the account is signed out. */
    fun reset() {
        val existing = instance
        instance = null
        runCatching {
            (existing?.parent as? ViewGroup)?.removeView(existing)
            existing?.stopLoading()
            existing?.clearHistory()
            existing?.destroy()
        }
    }

    /** A conversation the Messages tab should open when it is next shown. */
    var pendingConversation = androidx.compose.runtime.mutableStateOf<String?>(null)

    /** Tumblr's own route for a conversation with one blog. */
    fun conversationUrl(blog: String): String =
        "https://www.tumblr.com/messaging/" + android.net.Uri.encode(blog.trim())

    fun openConversation(blog: String) {
        if (blog.isNotBlank()) pendingConversation.value = blog.trim()
    }

    fun consumeConversation(): String? {
        val target = pendingConversation.value
        pendingConversation.value = null
        return target
    }

    fun obtain(context: Context): WebView {
        instance?.let { existing ->
            // A WebView cannot have two parents, so clear the old holder before
            // it goes back into a new one.
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }
        val created = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            CookieManager.getInstance().setAcceptCookie(true)
            // First-party messaging needs no third-party cookies, and accepting
            // them lets a page inside the session set cookies for other origins.
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?,
                ): Boolean {
                    val target = request?.url ?: return false
                    val host = target.host.orEmpty()
                    // This view carries the account's web session. Anything that is
                    // not Tumblr itself opens in the browser instead.
                    if (host.endsWith("tumblr.com") || host.isEmpty()) return false
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                target,
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    failed = false
                    loading = true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    loading = false
                    noteUrl(url)
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    noteUrl(url)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?,
                ) {
                    // Only the page itself counts. Blocked fonts, images and
                    // trackers fail constantly and used to raise this warning
                    // over a messenger that had loaded fine.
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
        }
        instance = created
        return created
    }

    /**
     * Unread conversations, read from the page this session already has open.
     *
     * The page is kept alive for the whole process, so asking it costs one script
     * call instead of building a WebView and loading Tumblr again. That is what
     * makes a one minute poll affordable.
     */
    suspend fun unreadCount(context: Context, blog: String, timeoutMs: Long = 20_000): Int? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            val web = obtain(context)
            if (web.url.isNullOrBlank()) web.loadUrl("https://www.tumblr.com/messaging")
            web.evaluateJavascript(HeadlessMessenger.script(blog)) { }
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(300)
                val deferred = kotlinx.coroutines.CompletableDeferred<String?>()
                web.evaluateJavascript("window.__embrReply || ''") { raw ->
                    val text = raw.orEmpty().trim().trim('"')
                    deferred.complete(if (text.isBlank() || text == "null") null else text)
                }
                val value = kotlinx.coroutines.withTimeoutOrNull(3000) { deferred.await() }
                    ?: continue
                return@withContext HeadlessMessenger.parseUnread(
                    value.replace("\\\"", "\""),
                )
            }
            null
        }

    /** Sends the messenger back to its start page, for a manual retry. */
    fun reload() {
        failed = false
        loading = true
        instance?.reload()
    }

    private val NON_BLOG_PATHS = setOf(
        "messaging",
        "dashboard",
        "explore",
        "search",
        "likes",
        "following",
        "inbox",
        "settings",
        "account",
        "login",
        "register",
        "new",
        "tagged",
        "api",
        "svc",
        "about",
        "help",
        "policy",
        "privacy",
        "post",
        "blog",
    )
}
