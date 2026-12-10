package dev.venus.embr.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Reads unread direct messages out of the messenger page itself.
 *
 * Tumblr's messaging endpoint answers 401 to every request the app can make, so
 * the page is the only thing that knows the count. A WebView of the same page,
 * sharing the app's cookie jar, renders that count and this reads it back.
 */
object HeadlessMessenger {

    /**
     * A one-line report of what the headless page actually saw, for working out
     * why a count is missing.
     */
    suspend fun diagnose(context: Context): String {
        val jar = runCatching {
            android.webkit.CookieManager.getInstance()
                .getCookie("https://www.tumblr.com").orEmpty()
        }.getOrNull().orEmpty()
        val names = jar.split("; ").filter { it.isNotBlank() }
            .map { it.substringBefore("=") }
        val raw = inspect(context, 30_000) ?: "no answer from the page"
        // evaluateJavascript hands back a JSON-encoded string, so the quotes are
        // escaped once more than the text itself.
        val text = raw.replace("\\\"", "\"").trim('"')
        val title = Regex("\"title\":\"(.*?)\"").find(text)?.groupValues?.getOrNull(1)
        val head = Regex("\"head\":\"(.*?)\"").find(text)?.groupValues?.getOrNull(1)
        return buildString {
            append("cookies: ")
            append(if (names.isEmpty()) "none" else names.joinToString(","))
            append(" | title: ")
            append(title ?: text.take(110))
            append(" | text: ")
            append(head?.take(90) ?: "-")
        }
    }

    /**
     * Unread conversations, or null when the page could not tell us. Null covers
     * "not signed in", "no badge on screen" and "took too long" alike, because a
     * background check must never invent a notification.
     */
    suspend fun unreadCount(context: Context, timeoutMs: Long = 30_000): Int? {
        val raw = inspect(context, timeoutMs) ?: return null
        return parse(raw)
    }

    /** Pulls a number out of the page report. Kept separate so it can be tested. */
    internal fun parse(raw: String): Int? {
        val decoded = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(
                raw.trim().trim('"').replace("\\\"", "\""),
            ) as? kotlinx.serialization.json.JsonObject
        }.getOrNull() ?: return null
        val title = decoded["title"]?.toString()?.trim('"').orEmpty()
        if (title.contains("Login", ignoreCase = true)) return null
        // A leading number in the title is the usual badge, "(3) Messages".
        Regex("^\\((\\d+)\\)").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.let { return it }
        val badges = (decoded["badges"] as? kotlinx.serialization.json.JsonArray) ?: return null
        for (badge in badges) {
            val text = badge.toString()
            Regex("=>\\s*(\\d+)").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.let { return it }
        }
        return null
    }

    /** Opens the messenger, waits for it, and returns what the page says. */
    suspend fun inspect(context: Context, timeoutMs: Long = 25_000): String? =
        suspendCancellableCoroutine { continuation ->
            val main = Handler(Looper.getMainLooper())
            var view: WebView? = null
            val done = CountDownLatch(1)
            var answered = false

            fun finish(value: String?) {
                if (answered) return
                answered = true
                main.post {
                    runCatching { view?.stopLoading() }
                    runCatching { view?.destroy() }
                }
                done.countDown()
                if (continuation.isActive) continuation.resume(value)
            }

            main.post {
                runCatching {
                    val web = build(context)
                    view = web
                    web.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(v: WebView?, url: String?) {
                            // Give the app's own JavaScript a moment to paint the
                            // badge after the page reports finished.
                            Handler(Looper.getMainLooper()).postDelayed({
                                v?.evaluateJavascript(SCRIPT) { json -> finish(json) }
                            }, 4000)
                        }
                    }
                    web.loadUrl("https://www.tumblr.com/messaging")
                }.onFailure { finish(null) }
            }

            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                finish(null)
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    private fun build(context: Context): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // The app's own WebView sets this; without it a page that reads its
        // session from an embedded frame stays logged out.
        android.webkit.CookieManager.getInstance()
            .setAcceptThirdPartyCookies(this, true)
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }

    private const val SCRIPT = """
        (function(){
          try {
            var title = document.title || '';
            var text = (document.body ? document.body.innerText : '') || '';
            var badges = [];
            var nodes = document.querySelectorAll('[aria-label],[data-testid],[class]');
            for (var i = 0; i < nodes.length && badges.length < 12; i++) {
              var el = nodes[i];
              var label = (el.getAttribute('aria-label')||'') + '|' + (el.getAttribute('data-testid')||'');
              if (/unread|message|badge|count/i.test(label)) {
                badges.push(label + ' => ' + (el.innerText||'').slice(0,40));
              }
            }
            return JSON.stringify({title: title, head: text.slice(0,300), badges: badges});
          } catch (e) { return 'error ' + e; }
        })()
    """
}
