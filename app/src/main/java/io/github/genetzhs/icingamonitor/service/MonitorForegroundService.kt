package io.github.genetzhs.icingamonitor.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.PulseApp
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.Severity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitorForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private lateinit var notifier: AlertNotifier
    private var lastSummaryText: String = ""

    override fun onCreate() {
        super.onCreate()
        notifier = AlertNotifier(this)
        val masterCount = (application as PulseApp).settingsStore.masters.value.size
        startForeground(
            AlertNotifier.FG_NOTIF_ID,
            notifier.buildForegroundNotification(
                LocaleHelper.localized(this).resources
                    .getQuantityString(R.plurals.fg_connecting_masters, masterCount, masterCount)
            )
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loopJob?.isActive != true) {
            startPollingLoop()
        }
        return START_STICKY
    }

    private fun startPollingLoop() {
        val app = application as PulseApp
        val repo = app.repository

        loopJob = serviceScope.launch {
            while (isActive) {
                val cfg = repo.settingsStore.settings.value
                if (!cfg.useForegroundService) {
                    stopSelf()
                    break
                }

                val snap = runCatching { repo.pollAll() }.getOrNull()
                if (snap != null) {
                    val active = snap.problems.filter { it.isHard && !it.isAcknowledged && !it.inDowntime }
                    val crit = active.filter { it.severity == Severity.CRITICAL || it.severity == Severity.DOWN }
                    val warnCount = active.count { it.severity == Severity.WARNING }
                    val unknCount = active.count { it.severity == Severity.UNKNOWN }
                    val down = snap.masterStatuses.values.filter { !it.isReachable }

                    val res = LocaleHelper.localized(this@MonitorForegroundService)
                    val title = when {
                        down.isNotEmpty() -> res.getString(
                            R.string.fg_master_offline,
                            down.joinToString { it.masterHost.substringBefore('.') }
                        )
                        crit.isNotEmpty() -> res.getString(R.string.fg_critical_count, crit.size)
                        else -> res.getString(R.string.fg_critical_none)
                    } + " · " + res.getString(R.string.fg_warn_count, warnCount) +
                        (if (unknCount > 0) " · " + res.getString(R.string.fg_unkn_count, unknCount) else "")

                    val critLine = if (crit.isNotEmpty()) {
                        crit.take(3).joinToString("\n") { "• ${it.hostName} — ${it.serviceName}" } +
                            (if (crit.size > 3) "\n" + res.resources.getQuantityString(
                                R.plurals.notif_more_count, crit.size - 3, crit.size - 3
                            ) else "") + "\n"
                    } else ""
                    val mastersLine = snap.masterStatuses.values.joinToString(" · ") {
                        val n = it.masterHost.substringBefore('.')
                        if (it.isReachable) "$n ✓" else "$n ✗"
                    }
                    val text = "$critLine$mastersLine"

                    // Re-post only when the visible state changes; every re-post counts as an
                    // "interruption" on OxygenOS (re-sorts / wakes the shade).
                    val key = "$title|$text"
                    if (key != lastSummaryText) {
                        lastSummaryText = key
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(AlertNotifier.FG_NOTIF_ID, notifier.buildForegroundNotification(text, title))
                    }
                }

                val intervalMs = cfg.pollIntervalMinutes.coerceIn(1, 15) * 60_000L
                delay(intervalMs)
            }
        }
    }

    override fun onDestroy() {
        loopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "io.github.genetzhs.icingamonitor.STOP_FG"

        fun start(context: Context) {
            val intent = Intent(context, MonitorForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            // stopService never throws; startService(ACTION_STOP) throws
            // IllegalStateException when the app is in the background and the service is not running.
            context.stopService(Intent(context, MonitorForegroundService::class.java))
        }
    }
}
