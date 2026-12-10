package io.github.genetzhs.icingamonitor.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.NagstamonApp
import io.github.genetzhs.icingamonitor.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Handles the ACK / Mute buttons on problem notifications without opening the app. */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(AlertNotifier.EXTRA_PROBLEM_KEY) ?: return
        val app = context.applicationContext as? NagstamonApp ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, key.hashCode())
        val pending = goAsync()

        scope.launch {
            val notifier = AlertNotifier(app)
            try {
                when (intent.action) {
                    ACTION_MUTE_1H -> {
                        app.settingsStore.muteKey(key, 1)
                        NotificationManagerCompat.from(app).cancel(notifId)
                    }
                    ACTION_ACK -> {
                        val repo = app.repository
                        // The process may have been restarted by the tap: poll to rebuild the snapshot.
                        val problem = repo.snapshot.value.problems.firstOrNull { it.key == key }
                            ?: repo.pollAll().problems.firstOrNull { it.key == key }
                        if (problem == null) {
                            NotificationManagerCompat.from(app).cancel(notifId)
                        } else {
                            val res = repo.acknowledgeProblem(problem)
                            if (res.isSuccess) {
                                NotificationManagerCompat.from(app).cancel(notifId)
                            } else {
                                val loc = LocaleHelper.localized(app)
                                notifier.notifyActionFailed(
                                    loc.getString(R.string.notif_ack_failed_title, problem.hostName),
                                    res.exceptionOrNull()?.message ?: loc.getString(R.string.notif_unknown_error)
                                )
                            }
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ACK = "io.github.genetzhs.icingamonitor.ACTION_ACK"
        const val ACTION_MUTE_1H = "io.github.genetzhs.icingamonitor.ACTION_MUTE_1H"
        const val EXTRA_NOTIF_ID = "notif_id"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
