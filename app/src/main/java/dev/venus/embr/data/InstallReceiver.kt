package dev.venus.embr.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The system package installer answers a commit on this receiver. Nothing is
 * installed without the user's confirmation; this only reports how it ended.
 */
class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            android.content.pm.PackageInstaller.EXTRA_STATUS,
            android.content.pm.PackageInstaller.STATUS_FAILURE,
        )
        val message = intent.getStringExtra(
            android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE,
        )
        android.util.Log.i("Embr", "install status=$status $message")
        if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Older releases send the confirmation here rather than showing it.
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
            }
            return
        }
        if (status != android.content.pm.PackageInstaller.STATUS_SUCCESS) {
            android.util.Log.w("Embr", "install failed: " + message.orEmpty())
        }
    }
}
