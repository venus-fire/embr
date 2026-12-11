package dev.venus.embr.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Blog themes, kept process-wide and shared by every screen. This was per-API
 * before, which meant two API instances could each pay for the same blog, and
 * nothing was written to disk.
 */
object ThemeCache {
    val themes = mutableStateMapOf<String, BlogTheme?>()
}

/**
 * What the app remembers between launches: the feeds it was showing and every
 * blog theme it has learned. Written as one JSON file in the app's files
 * directory, which survives a cache clear but not a data wipe.
 */
@Serializable
data class PersistedCache(
    val dashboard: List<TumblrPost> = emptyList(),
    val timelines: Map<String, List<TumblrPost>> = emptyMap(),
    val activity: List<ActivityItem> = emptyList(),
    val likes: List<TumblrPost> = emptyList(),
    val likesTotal: Int = 0,
    val following: List<FollowedBlog> = emptyList(),
    val followingTotal: Int = 0,
    val themes: Map<String, BlogTheme?> = emptyMap(),
    val myBlogs: List<UserBlog> = emptyList(),
    val positions: Map<String, List<Int>> = emptyMap(),
    val topKeys: Map<String, String> = emptyMap(),
    val navReturn: Map<String, String> = emptyMap(),
    val navReturnPos: Map<String, List<Int>> = emptyMap(),
    val readActivity: Map<String, Boolean> = emptyMap(),
    val seenPosts: Map<String, Boolean> = emptyMap(),
    val liked: Map<String, Boolean> = emptyMap(),
    val rebloggedTo: Map<String, String> = emptyMap(),
)

class CacheStore(context: Context) {

    private val file = File(context.filesDir, "embr-cache.json")
    private val json = Json {
        ignoreUnknownKeys = true
        // Tumblr sends explicit nulls for fields it does not use on a type, such
        // as link_author on a text post. Without this, one null in one post fails
        // the whole page.
        coerceInputValues = true
        encodeDefaults = true
    }

    suspend fun load(): PersistedCache? = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) return@runCatching null
            json.decodeFromString<PersistedCache>(file.readText())
        }.getOrNull()
    }

    suspend fun save(cache: PersistedCache) = withContext(Dispatchers.IO) {
        runCatching {
            // Write beside the real file and rename, so a kill mid-write cannot
            // leave a truncated cache that fails to parse on next launch.
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.encodeToString(PersistedCache.serializer(), cache))
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText())
                temp.delete()
            }
        }
        Unit
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { file.delete() }
        Unit
    }
}

/**
 * Writes the cache as soon as something worth keeping changes, instead of
 * waiting for the debounced save. Image rows, appended pages and scroll
 * positions all go through here, so a kill straight after scrolling still finds
 * them on disk.
 */
object CacheWriter {

    private var store: CacheStore? = null
    private val lock = kotlinx.coroutines.sync.Mutex()

    fun attach(context: android.content.Context) {
        if (store == null) store = CacheStore(context)
    }

    fun saveNow() {
        val target = store ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            lock.withLock {
                runCatching { target.save(snapshotCache()) }
            }
        }
    }
}

/** Fills the in-memory caches from a stored snapshot. */
fun applyPersisted(cache: PersistedCache) {
    AppCache.dashboard.value = cache.dashboard
    AppCache.timelines.clear()
    AppCache.timelines.putAll(cache.timelines)
    AppCache.activity.value = cache.activity
    AppCache.likes.value = cache.likes
    AppCache.likesTotal.value = cache.likesTotal
    AppCache.following.value = cache.following
    AppCache.followingTotal.value = cache.followingTotal
    AppCache.myBlogs.value = cache.myBlogs
    ThemeCache.themes.clear()
    ThemeCache.themes.putAll(cache.themes)
    AppCache.positions.clear()
    AppCache.topKeys.clear()
    AppCache.topKeys.putAll(cache.topKeys)
    AppCache.navReturn.clear()
    AppCache.navReturn.putAll(cache.navReturn)
    AppCache.navReturnPos.clear()
    cache.navReturnPos.forEach { (key, value) ->
        AppCache.navReturnPos[key] = (value.getOrNull(0) ?: 0) to (value.getOrNull(1) ?: 0)
    }
    cache.positions.forEach { (key, value) ->
        AppCache.positions[key] = (value.getOrNull(0) ?: 0) to (value.getOrNull(1) ?: 0)
    }
    InteractionIndex.liked.clear()
    InteractionIndex.liked.putAll(cache.liked)
    InteractionIndex.rebloggedTo.clear()
    InteractionIndex.rebloggedTo.putAll(cache.rebloggedTo)
    // These were saved but never restored, which is why cleared activity dots came
    // back after every restart and the seen history looked empty on a new launch.
    AppCache.readActivity.clear()
    AppCache.readActivity.putAll(cache.readActivity)
    AppCache.seenPosts.clear()
    AppCache.seenPosts.putAll(cache.seenPosts)
}

/** The snapshot to write. */
fun snapshotCache(): PersistedCache = PersistedCache(
    dashboard = AppCache.dashboard.value,
    timelines = AppCache.timelines.toMap(),
    activity = AppCache.activity.value,
    likes = AppCache.likes.value,
    likesTotal = AppCache.likesTotal.value,
    following = AppCache.following.value,
    followingTotal = AppCache.followingTotal.value,
    themes = ThemeCache.themes.toMap(),
    myBlogs = AppCache.myBlogs.value,
    positions = AppCache.positions.mapValues { listOf(it.value.first, it.value.second) },
    topKeys = AppCache.topKeys.toMap(),
    navReturn = AppCache.navReturn.toMap(),
    navReturnPos = AppCache.navReturnPos.mapValues { listOf(it.value.first, it.value.second) },
    readActivity = AppCache.readActivity.toMap(),
    seenPosts = AppCache.seenPosts.toMap(),
    liked = InteractionIndex.liked.toMap(),
    rebloggedTo = InteractionIndex.rebloggedTo.toMap(),
)
