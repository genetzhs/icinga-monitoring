package io.github.genetzhs.icingamonitor.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import io.github.genetzhs.icingamonitor.NagstamonApp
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
        startForeground(
            AlertNotifier.FG_NOTIF_ID,
            notifier.buildForegroundNotification("Connecting to 2 masters…")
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
        val app = application as NagstamonApp
        val repo = app.repository

        loopJob = serviceScope.launch {
            while (isActive) {
                val cfg = repo.settingsStore.settings.value
                if (!cfg.useForegroundService) {
                    stopSelf()
                    break
                }

                val snap = runCatching { repo.pollAll(notifyOnNew = true) }.getOrNull()
                if (snap != null) {
                    val active = snap.problems.filter { it.isHard && !it.isAcknowledged && !it.inDowntime }
                    val crit = active.filter { it.severity == Severity.CRITICAL || it.severity == Severity.DOWN }
                    val warnCount = active.count { it.severity == Severity.WARNING }
                    val unknCount = active.count { it.severity == Severity.UNKNOWN }
                    val down = snap.masterStatuses.values.filter { !it.isReachable }

                    val title = when {
                        down.isNotEmpty() -> "⚠ Master offline: " + down.joinToString { it.masterHost.substringBefore('.') }
                        crit.isNotEmpty() -> "🔴 ${crit.size} Critical"
                        else -> "🟢 0 Critical"
                    } + " · 🟠 $warnCount warn" + (if (unknCount > 0) " · 🟣 $unknCount unkn" else "")

                    val critLine = if (crit.isNotEmpty()) {
                        crit.take(3).joinToString("\n") { "• ${it.hostName} — ${it.serviceName}" } +
                            (if (crit.size > 3) "\n+${crit.size - 3} ακόμη" else "") + "\n"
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
            val intent = Intent(context, MonitorForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
