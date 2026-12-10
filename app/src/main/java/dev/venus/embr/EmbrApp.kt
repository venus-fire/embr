package dev.venus.embr

import android.app.Application
import android.webkit.WebView
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

class EmbrApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        // Debug builds only: lets the sign-in WebView be inspected over adb with
        // chrome://inspect while the authorize page is being worked on.
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        dev.venus.embr.data.CacheWriter.attach(this)

    }

    /**
     * Pictures stay on disk, so a feed read once opens without refetching every
     * avatar and photo, and a post scrolled past still shows its images after a
     * restart.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache {
            MemoryCache.Builder(this).maxSizePercent(0.2).build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(filesDir.resolve("image-cache"))
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }
        .build()
}
