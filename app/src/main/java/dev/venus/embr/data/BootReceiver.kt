package dev.venus.embr.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Puts the checks back after a reboot when the reader has asked for that. Both the
 * WorkManager job and the foreground service end with a restart, so without this
 * nothing is checked until the app is opened again.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = intent.action
        if (event != Intent.ACTION_BOOT_COMPLETED &&
            event != "android.intent.action.QUICKBOOT_POWERON"
        ) return
        val settings = AppSettings(context)
        if (!settings.backgroundChecks || !settings.startAtBoot) return
        android.util.Log.i("Embr", "boot: restarting checks")
        ActivityWorker.sync(context)
        // Android 14 and later restrict some foreground service types at boot, so a
        // refusal here is logged and the timer keeps working until the app opens.
        runCatching { CheckService.sync(context) }
            .onFailure { android.util.Log.w("Embr", "boot: service refused ${it.message}") }
    }
}
