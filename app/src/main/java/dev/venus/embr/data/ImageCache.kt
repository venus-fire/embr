package dev.venus.embr.data

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File

/**
 * The picture cache, sized by the setting in Settings > Data. Coil evicts its
 * least recently used entries when it passes the limit, so the oldest pictures are
 * the ones that go.
 */
object ImageCache {

    /** Used when the reader sets no limit. Big enough to be a limit in name only. */
    private const val NO_LIMIT_BYTES = 2L * 1024 * 1024 * 1024

    fun bytesFor(limitMb: Int): Long =
        if (limitMb <= 0) NO_LIMIT_BYTES else limitMb.toLong() * 1024 * 1024

    fun build(context: Context): ImageLoader {
        val limit = bytesFor(AppSettings(context).cacheLimitMb)
        return ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder(context).maxSizePercent(0.2).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.filesDir, "image-cache"))
                    .maxSizeBytes(limit)
                    .build()
            }
            .build()
    }

    /**
     * Rebuilds the loader so a new limit takes effect without a restart, and trims
     * the directory at once rather than waiting for the next picture to be stored.
     */
    fun apply(context: Context) {
        runCatching { coil.Coil.setImageLoader(build(context)) }
        val limit = bytesFor(AppSettings(context).cacheLimitMb)
        runCatching { trim(File(context.filesDir, "image-cache"), limit) }
    }

    /** Deletes the oldest files until the directory is back under [limit]. */
    fun trim(dir: File, limit: Long) {
        if (!dir.isDirectory) return
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        var total = files.sumOf { it.length() }
        if (total <= limit) return
        android.util.Log.i("Embr", "image cache trim: ${total / 1024} KiB over")
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= limit * 9 / 10) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }
}
