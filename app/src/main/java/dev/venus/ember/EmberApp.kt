package dev.venus.ember

import android.app.Application
import android.webkit.WebView

class EmberApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Debug builds only: lets the sign-in WebView be inspected over adb with
        // chrome://inspect while the authorize page is being worked on.
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }
}
