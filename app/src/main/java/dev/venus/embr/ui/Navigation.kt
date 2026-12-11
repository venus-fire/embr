package dev.venus.embr.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Opens a blog's timeline from anywhere it appears: a card's attribution, a
 * reblog generation, a note row, a header. Provided once at the home screen so
 * every nested component can call it without threading a callback through five
 * layers.
 */
val LocalOpenBlog = compositionLocalOf<(String) -> Unit> { {} }

/**
 * Says whether a post detail is covering its screen. The shell uses it to take
 * the bottom navigation bar out of the way, since the detail screen brings its
 * own bar and two stacked bars read as clutter.
 */
class DetailHost {
    var isOpen by mutableStateOf(false)
}

val LocalDetailHost = compositionLocalOf { DetailHost() }

/** Opens the settings screen. Provided by the shell, used by the dashboard gear. */
val LocalOpenSettings = compositionLocalOf<() -> Unit> { {} }

/**
 * A request to open one post, from outside the feed that owns it. A notification
 * tap sets this; the dashboard picks it up and opens the post detail.
 */
object PostOpener {
    var request by mutableStateOf<Pair<String, String>?>(null)
}

/**
 * `runCatching` and `catch (Exception)` both swallow cancellation, which turns
 * leaving a screen mid-load into a failure message on the next open. Every catch
 * that turns a throwable into screen state calls this first.
 */
internal fun Throwable.rethrowIfCancelled() {
    if (this is kotlinx.coroutines.CancellationException) throw this
}
