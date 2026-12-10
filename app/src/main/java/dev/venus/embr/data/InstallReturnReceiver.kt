package dev.venus.embr.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Fires shortly after an update was handed to the installer. Android does not
 * always leave the installer's Open button behind for an app that updates itself,
 * so this posts a notification that brings Embr back.
 */
class InstallReturnReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Notify.showUpdated(context)
    }
}
