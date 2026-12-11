package dev.venus.embr.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Reads unread direct messages out of the messenger page.
 *
 * Tumblr answers 401 to every direct request for messaging data, including one
 * signed with OAuth, so the only thing that can ask is the page itself. This
 * opens the messenger offscreen, lets it authenticate with the browser session,
 * and then runs the request from inside that page, where the browser supplies
 * whatever the endpoint actually wants.
 *
 * Everything fails to null rather than throwing: a background check must never
 * invent a notification.
 */
object HeadlessMessenger {

    private const val PAGE = "https://www.tumblr.com/messaging"

    /** Unread conversations, or null when the page could not tell us. */
    suspend fun unreadCount(context: Context, blog: String, timeoutMs: Long = 45_000): Int? {
        val reply = runInPage(context, blog, timeoutMs) ?: return null
        return parseUnread(reply)
    }

    /**
     * The bearer token the messenger page keeps in `sessionStorage`.
     *
     * That token is what makes the web messenger's own API reachable from the
     * app: `www.tumblr.com/api/v2/conversations` accepts it, while every
     * third-party attempt with an OAuth token is refused.
     */
    suspend fun session(context: Context, blog: String, timeoutMs: Long = 45_000): String? {
        val result = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val done = CountDownLatch(1)
        val main = Handler(Looper.getMainLooper())
        var view: WebView? = null
        var finished = false

        fun finish(value: String?) {
            if (finished) return
            finished = true
            result.set(value)
            main.post {
                runCatching { view?.stopLoading() }
                runCatching { view?.destroy() }
            }
            done.countDown()
        }

        main.post {
            runCatching {
                val web = build(context)
                view = web
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView?, url: String?) {
                        android.util.Log.i("EmbrMsg", "session page finished: " + url)
                        main.postDelayed({
                            v?.evaluateJavascript(
                                "sessionStorage.getItem('krakenSession') || ''",
                            ) { value ->
                                val text = unescapeEval(value.orEmpty()).trim()
                                android.util.Log.i("EmbrMsg", "session raw=" + value + " parsed len=" + text.length)
                                finish(text.ifBlank { null })
                            }
                        }, 5000)
                    }
                }
                web.loadUrl(PAGE)
            }.onFailure {
                android.util.Log.w("EmbrMsg", "session webview failed: " + it)
                finish(null)
            }
        }

        if (!kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                // The WebView's callbacks run on the main thread, so waiting on it
                // there would deadlock the page load and time out every time.
                done.await(timeoutMs, TimeUnit.MILLISECONDS)
            }
        ) {
            android.util.Log.w("EmbrMsg", "session timed out")
            finish(null)
        }
        return result.get()
    }

    /** What the page reported, for the Check messages now button. */
    suspend fun diagnose(context: Context, blog: String): String {
        val cookies = runCatching {
            android.webkit.CookieManager.getInstance()
                .getCookie("https://www.tumblr.com").orEmpty()
        }.getOrNull().orEmpty()
        val reply = runInPage(context, blog, 45_000)
            ?: return "cookies: " + cookieNames(cookies) + " | the page gave no answer"
        return "cookies: " + cookieNames(cookies) + " | reply: " + reply.take(150)
    }

    private fun cookieNames(raw: String) = raw.split("; ")
        .filter { it.isNotBlank() }
        .joinToString(",") { it.substringBefore("=") }

    /**
     * Loads the messenger, then asks its own origin for the conversation list.
     * Returns the reply text, or a short status line when the call was refused.
     */
    private suspend fun runInPage(context: Context, blog: String, timeoutMs: Long): String? {
        val result = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val done = CountDownLatch(1)
        val main = Handler(Looper.getMainLooper())
        var view: WebView? = null
        var finished = false

        fun finish(value: String?) {
            if (finished) return
            finished = true
            result.set(value)
            main.post {
                runCatching { view?.stopLoading() }
                runCatching { view?.destroy() }
            }
            done.countDown()
        }

        main.post {
            runCatching {
                val web = build(context)
                view = web
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView?, url: String?) {
                        // The conversation list is drawn by script after the page
                        // says it finished, so the fetch waits for that.
                        main.postDelayed({
                            v?.evaluateJavascript(script(blog)) { }
                            poll(v, 40, ::finish)
                        }, 5000)
                    }
                }
                web.loadUrl(PAGE)
            }.onFailure { finish(null) }
        }

        if (!kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                done.await(timeoutMs, TimeUnit.MILLISECONDS)
            }
        ) {
            finish(null)
        }
        return result.get()
    }

    /** Reads `window.__embrReply` until the injected fetch has filled it in. */
    private fun poll(view: WebView?, attempts: Int, finish: (String?) -> Unit) {
        if (attempts <= 0 || view == null) return
        view.evaluateJavascript("window.__embrReply || ''") { value ->
            val text = unescapeEval(value.orEmpty()).trim()
            if (text.isNotBlank()) {
                finish(text)
            } else {
                Handler(Looper.getMainLooper()).postDelayed({
                    poll(view, attempts - 1, finish)
                }, 250)
            }
        }
    }

    /**
     * `evaluateJavascript` returns a JSON string literal, so the payload arrives
     * with its quotes and newlines escaped one extra time.
     */
    private fun unescapeEval(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed == "null") return ""
        return runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(trimmed)
                .let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content ?: trimmed }
        }.getOrDefault(trimmed)
    }

    /**
     * The conversation list, asked for from inside the page. `status` is kept so
     * a refusal is visible instead of looking like zero messages.
     */
    /** Quotes a value as a JavaScript string literal, quotes and all. */
    private fun jsString(value: String): String =
        org.json.JSONObject.quote(value)

    internal fun script(blog: String): String = """
        (function(){
          window.__embrReply = '';
          var participant = ${jsString(blog + ".tumblr.com")};
          fetch('/svc/conversations?participant=' + encodeURIComponent(participant),
                {credentials: 'include', headers: {'X-Requested-With': 'XMLHttpRequest'}})
            .then(function(r){ return r.text().then(function(t){
               window.__embrReply = JSON.stringify({status: r.status, body: t.slice(0, 200000)});
            }); })
            .catch(function(e){ window.__embrReply = JSON.stringify({status: -1, body: String(e)}); });
        })()
    """

    /**
     * Sums `unread_messages_count` across the conversation list. A payload with
     * no such field is zero unread, which is a real answer; a refused call is not.
     */
    internal fun parseUnread(reply: String): Int? {
        val root = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(reply)
        }.getOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
        val status = (root["status"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toIntOrNull() ?: return null
        if (status != 200) return null
        val body = (root["body"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            ?: return null
        val payload = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(body)
        }.getOrNull() ?: return null
        // The payload is {"meta":..., "response":{"conversations":[...]}}.
        fun arrayFrom(element: kotlinx.serialization.json.JsonElement?): kotlinx.serialization.json.JsonArray? =
            when (element) {
                is kotlinx.serialization.json.JsonArray -> element
                is kotlinx.serialization.json.JsonObject -> {
                    val list = element["conversations"] ?: element["data"]
                    list as? kotlinx.serialization.json.JsonArray
                }
                else -> null
            }

        val array = when (payload) {
            is kotlinx.serialization.json.JsonObject ->
                arrayFrom(payload["response"]) ?: arrayFrom(payload)
            is kotlinx.serialization.json.JsonArray -> payload
            else -> null
        } ?: return 0
        var total = 0
        array.forEach { element ->
            val obj = element as? kotlinx.serialization.json.JsonObject ?: return@forEach
            val count = (obj["unread_messages_count"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toIntOrNull() ?: 0
            total += count
        }
        return total
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun build(context: Context): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    }
}
