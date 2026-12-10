package dev.venus.embr.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class GhAsset(
    val name: String = "",
    @SerialName("browser_download_url") val url: String = "",
    val size: Long = 0,
)

@Serializable
data class GhRelease(
    @SerialName("tag_name") val tag: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GhAsset> = emptyList(),
) {
    /** The version this tag names, without the leading v. */
    val version: String get() = tag.removePrefix("v").trim()

    val apkUrl: String
        get() = assets.firstOrNull { it.name.endsWith(".apk") }?.url ?: ""
}

/**
 * Update state for the whole app. The check runs once per launch when updates
 * are on, and the result is shown as a card on the dashboard rather than as a
 * dialog, so it can be scrolled past or ignored.
 */
object UpdateState {
    var checking by mutableStateOf(false)
        private set
    var release by mutableStateOf<GhRelease?>(null)
        private set
    var installing by mutableStateOf(false)

    /** 0 to 1 while the APK is coming down; -1 when there is nothing to show. */
    var progress by mutableStateOf(-1f)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun clearMessage() {
        message = null
    }

    fun markInstallPromptShown() {
        installing = false
        message = "Finish the install in the next screen."
    }

    fun reportInstallResult(success: Boolean, detail: String?) {
        message = if (success) null else "Install failed: ${detail ?: "unknown reason"}"
        installing = false
    }

    suspend fun check(settings: AppSettings, currentVersion: String) {
        if (!settings.updatesEnabled) {
            release = null
            return
        }
        checking = true
        val found = runCatching { Updates.latestRelease() }.getOrNull()
        release = if (found != null && Updates.isNewer(found.version, currentVersion)) {
            if (found.version == settings.skippedVersion) null else found
        } else {
            null
        }
        checking = false
    }

    fun skip(settings: AppSettings) {
        release?.let { settings.skippedVersion = it.version }
        release = null
    }

    fun stopAsking(settings: AppSettings) {
        settings.updatesEnabled = false
        release = null
    }

    suspend fun downloadAndInstall(context: Context) {
        val found = release ?: return
        if (found.apkUrl.isBlank()) {
            message = "That release has no APK attached."
            return
        }
        installing = true
        progress = 0f
        message = null
        runCatching { Updates.download(
            context,
            found.apkUrl,
            found.assets.firstOrNull { it.name.endsWith(".apk") }?.size ?: 0,
        ) { done, total ->
            progress = if (total > 0) (done.toFloat() / total.toFloat()) else -1f
        } }
            .onSuccess { file ->
                // The notification path hands the file to the installer itself, so
                // the signature is checked here, once, for both paths.
                if (!Updates.signedLikeInstalled(context, file)) {
                    message = "That download is not signed by the key this copy of Embr " +
                        "was installed with, so it was not installed."
                    file.delete()
                    return@onSuccess
                }
                val launched = Updates.install(context, file)
                if (launched) {
                    message = "Preparing the install"
                    // The app stays where it is behind the installer. Sending it to
                    // the background here made the installer's Open button resume a
                    // task Android had already dropped.
                } else if (android.os.Build.VERSION.SDK_INT >= 26 &&
                    !context.packageManager.canRequestPackageInstalls()
                ) {
                    message = "Allow Embr to install unknown apps in the screen that just " +
                        "opened, then press update again."
                } else {
                    // Backgrounded, so Android blocked the installer. Hand it over
                    // as a notification instead of showing an error.
                    Notify.createChannels(context)
                    Notify.showInstallReady(context, file)
                    message = "Android would not open the installer from here. Tap the notification to try again."
                }
            }
            .onFailure {
                message = if (it is java.io.IOException) {
                    "The download did not finish. Check the connection."
                } else {
                    it.message ?: "the download failed"
                }
                android.util.Log.w("Embr", "update download failed: ${it.message}")
            }
        installing = false
        progress = -1f
    }
}

object Updates {

    private const val API = "https://api.github.com/repos/venus-fire/embr/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun latestRelease(): GhRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Embr-updater")
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            json.decodeFromString<GhRelease>(body)
        }
    }

    /** True when [candidate] is a later version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parts(candidate)
        val b = parts(current)
        for (index in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrElse(index) { 0 }
            val right = b.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private fun parts(version: String): List<Int> =
        version.split('-', '+').first()
            .split('.')
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }

    /** Largest APK this app will accept from a release, in bytes. */
    private const val MAX_APK = 120L * 1024 * 1024

    suspend fun download(
        context: Context,
        url: String,
        expectedSize: Long = 0,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        // The release URL is data from a server. Refusing anything that is not
        // https, and anything that is not roughly the size the release claims,
        // keeps a tampered release from pointing the app at an arbitrary host.
        require(url.startsWith("https://", ignoreCase = true)) {
            "the release points at a download that is not https"
        }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "embr-update.apk")
        if (target.exists()) target.delete()
        val request = Request.Builder().url(url).header("User-Agent", "Embr-updater").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("download answered ${response.code}")
            val body = response.body ?: throw IOException("empty download")
            val total = body.contentLength()
            val ceiling = when {
                expectedSize > 0 && expectedSize < MAX_APK -> expectedSize + 1
                else -> MAX_APK
            }
            if (total > ceiling) throw IOException("download is larger than the release says")
            var written = 0L
            target.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                val input = body.byteStream()
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    written += read
                    if (written > ceiling) throw IOException("download is larger than the release says")
                    onProgress(written, total)
                }
                out.flush()
            }
        }
        target
    }

    /**
     * True when the APK is signed by the key that signed the installed app, so an
     * update cannot arrive from somewhere else and be installed silently.
     */
    /**
     * The system installer, by package name first and by the platform flag second.
     * The flag matters because the package name has changed between Android
     * versions and vendors.
     */
    private fun resolveInstaller(
        context: Context,
        intent: Intent,
    ): android.content.pm.ResolveInfo? {
        val handlers = context.packageManager.queryIntentActivities(intent, 0)
        android.util.Log.i(
            "Embr",
            "install handlers: " + handlers.joinToString { it.activityInfo.packageName },
        )
        return handlers.firstOrNull {
            it.activityInfo.packageName.contains("packageinstaller", ignoreCase = true)
        } ?: handlers.firstOrNull {
            (it.activityInfo.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
        }
    }

    /**
     * Android does not always leave the installer's Open button for an app that
     * updates itself. This posts a way back in once the install has had time to
     * finish, whether or not the installer stays up.
     */
    private fun scheduleReturnReminder(context: Context) {
        val manager = context.getSystemService(android.app.AlarmManager::class.java) ?: return
        val intent = Intent(context, InstallReturnReceiver::class.java)
        val pending = android.app.PendingIntent.getBroadcast(
            context,
            4815,
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            manager.set(
                android.app.AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 40_000,
                pending,
            )
        }
    }

    internal fun signedLikeInstalled(context: Context, file: java.io.File): Boolean = runCatching {
        val pm = context.packageManager
        // GET_SIGNING_CERTIFICATES exists from API 28; before that the older flag
        // is the only way to read a signer, and returning false there would refuse
        // every update on Android 8 and 9.
        val flags = if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            android.content.pm.PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: return@runCatching false
        if (archive.packageName != context.packageName) return@runCatching false
        @Suppress("DEPRECATION")
        fun certs(info: android.content.pm.PackageInfo): List<List<Byte>> =
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.signingInfo?.apkContentsSigners?.map { it.toByteArray().toList() }.orEmpty()
            } else {
                info.signatures?.map { it.toByteArray().toList() }.orEmpty()
            }
        val incoming = certs(archive)
        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        val current = certs(installedInfo)
        incoming.isNotEmpty() && incoming == current
    }.getOrDefault(false)

    /**
     * Hands the APK to the system installer.
     *
     * A plain ACTION_VIEW lands on an "Open with" chooser on a phone with more
     * than one APK handler, so the intent is addressed to the installer package
     * directly. The system still shows its own confirm screen, which is the only
     * way a sideloaded app can install anything.
     */
    fun install(context: Context, file: File): Boolean {
        // Android will refuse the installer without this, and the refusal shows up
        // only as the dialogue never appearing. Ask for the permission first and
        // take the reader to the screen that grants it.
        if (android.os.Build.VERSION.SDK_INT >= 26 &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            android.util.Log.w("Embr", "install blocked: unknown sources not allowed")
            runCatching {
                context.startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return false
        }
        // The APK must be signed by the same key as the copy already installed.
        // Android refuses the upgrade anyway, but it says only "app not installed";
        // this refuses it here, with a reason, before the installer opens.
        if (!signedLikeInstalled(context, file)) {
            android.util.Log.w("Embr", "update refused: signer does not match the installed app")
            return false
        }
        // Three attempts, in the order that keeps the handoff on screen.
        //
        // 1. The installer activity by component. Querying intents finds nothing
        //    for an APK type on current Android, but the component is exported and
        //    resolves, and launching an activity from our own foreground activity
        //    is what shows the install screen over the app rather than dropping it.
        val uri: Uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }.getOrElse { failure ->
            android.util.Log.w("Embr", "no content uri for the update: ${failure.message}")
            return false
        }
        // The installer's package name differs between builds: Google's is
        // com.google.android.packageinstaller, AOSP and de-Googled phones use
        // com.android.packageinstaller. Only the installed ones are tried.
        val candidates = listOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
        ).filter { name ->
            runCatching { context.packageManager.getPackageInfo(name, 0); true }.getOrDefault(false)
        }
        android.util.Log.i("Embr", "installers present: $candidates")

        var opened = false
        for (installerPackage in candidates) {
            runCatching {
                context.grantUriPermission(
                    installerPackage,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            for (action in listOf(Intent.ACTION_INSTALL_PACKAGE, Intent.ACTION_VIEW)) {
                val attempt = runCatching {
                    context.startActivity(
                        Intent(action).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            clipData = android.content.ClipData.newRawUri(null, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            // Its own task, so the install screen outlives this app
                            // being replaced underneath it.
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            setPackage(installerPackage)
                            component = android.content.ComponentName(
                                installerPackage,
                                "com.android.packageinstaller.PackageInstallerActivity",
                            )
                        },
                    )
                    true
                }
                if (attempt.isSuccess) {
                    android.util.Log.i("Embr", "installer opened: $installerPackage $action")
                    opened = true
                    break
                }
                // The component path can be wrong even when the package is right; an
                // unaddressed intent within that package still reaches it.
                val loose = runCatching {
                    context.startActivity(
                        Intent(action).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            clipData = android.content.ClipData.newRawUri(null, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            setPackage(installerPackage)
                        },
                    )
                    true
                }
                if (loose.isSuccess) {
                    android.util.Log.i("Embr", "installer opened loose: $installerPackage $action")
                    opened = true
                    break
                }
                android.util.Log.w("Embr", "installer refused $installerPackage $action")
            }
            if (opened) break
        }
        if (opened) {
            scheduleReturnReminder(context)
            return true
        }

        // 2. A package installer session. The confirmation arrives as a broadcast
        //    that InstallReceiver turns into the system dialog.
        if (runCatching {
            val installer = context.packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            )
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("embr-update", 0, file.length()).use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                    session.fsync(output)
                }
                val callback = android.app.PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, InstallReceiver::class.java),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_MUTABLE,
                )
                session.commit(callback.intentSender)
            }
            android.util.Log.i("Embr", "install session committed: $sessionId")
            scheduleReturnReminder(context)
            true
        }.getOrDefault(false)) return true

        // 3. Nothing answered. The notification the download screen already knows
        // about is the last way in, so say so plainly instead of failing silently.
        android.util.Log.w("Embr", "every install path failed")
        return false
    }

}

/** A short-lived message shown above the navigation bar. */
object Notices {
    var message by mutableStateOf<String?>(null)
        private set

    /** Where the notice should sit, in window pixels. */
    var anchorX by mutableStateOf(0f)
        private set
    var anchorY by mutableStateOf(0f)
        private set

    fun show(text: String, x: Float = Float.NaN, y: Float = Float.NaN) {
        message = text
        if (!x.isNaN()) anchorX = x
        if (!y.isNaN()) anchorY = y
    }

    fun clear() {
        message = null
    }
}
