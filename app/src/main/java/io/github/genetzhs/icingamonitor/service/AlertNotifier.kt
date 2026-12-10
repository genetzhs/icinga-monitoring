package io.github.genetzhs.icingamonitor.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.genetzhs.icingamonitor.MainActivity
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.Severity

class AlertNotifier(private val context: Context) {

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val fgChannel = NotificationChannel(
            CH_FOREGROUND,
            "Background Monitor",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status for Icinga2 polling service"
            setShowBadge(false)
        }

        val critChannel = NotificationChannel(
            CH_CRITICAL,
            "Critical & Host Down",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts for CRITICAL services and DOWN hosts"
            enableVibration(true)
        }

        val warnChannel = NotificationChannel(
            CH_WARNING,
            "Warnings",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts for WARNING services (enable in Settings)"
        }

        val unknChannel = NotificationChannel(
            CH_UNKNOWN,
            "Unknown States",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts for UNKNOWN services (enable in Settings)"
        }

        nm.createNotificationChannels(listOf(fgChannel, critChannel, warnChannel, unknChannel))
    }

    fun buildForegroundNotification(summary: String, title: String = "Nagstamon Active"): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CH_FOREGROUND)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(pi)
            .build()
    }

    private fun severityEmoji(sev: Severity): String = when (sev) {
        Severity.DOWN -> "⛔"
        Severity.CRITICAL -> "🔴"
        Severity.WARNING -> "🟠"
        Severity.UNKNOWN -> "🟣"
    }

    private fun shortMaster(host: String): String = host.substringBefore('.')

    fun notifyProblems(problems: List<IcingaProblem>) {
        if (problems.isEmpty()) return
        problems.forEach { notifyProblem(it) }
        if (problems.size < 2) return

        val anyCrit = problems.any { it.severity == Severity.CRITICAL || it.severity == Severity.DOWN }
        val inbox = NotificationCompat.InboxStyle()
        problems.take(6).forEach { p ->
            inbox.addLine("${severityEmoji(p.severity)} ${p.hostName} — ${p.serviceName}")
        }
        if (problems.size > 6) inbox.addLine("+${problems.size - 6} ακόμη")
        inbox.setSummaryText("${problems.size} νέα alerts")

        val summary = NotificationCompat.Builder(context, if (anyCrit) CH_CRITICAL else CH_WARNING)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("${problems.size} νέα alerts")
            .setContentText(problems.joinToString(", ") { it.hostName }.take(120))
            .setStyle(inbox)
            .setGroup(GROUP_ALERTS)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .build()
        if (hasPermission()) {
            NotificationManagerCompat.from(context).notify(SUMMARY_ID, summary)
        }
    }

    private fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    fun notifyProblem(problem: IcingaProblem) {
        if (!hasPermission()) return

        val channel = when (problem.severity) {
            Severity.DOWN, Severity.CRITICAL -> CH_CRITICAL
            Severity.WARNING -> CH_WARNING
            Severity.UNKNOWN -> CH_UNKNOWN
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PROBLEM_KEY, problem.key)
        }
        val pi = PendingIntent.getActivity(
            context, problem.key.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notifId = problem.key.hashCode()
        fun actionIntent(action: String, requestOffset: Int): PendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + requestOffset,
            Intent(context, NotificationActionReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_PROBLEM_KEY, problem.key)
                putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val what = if (problem.isHostProblem) "Host DOWN" else problem.serviceName
        val title = "${severityEmoji(problem.severity)} ${problem.hostName} — $what"
        val reason = problem.output.lineSequence().firstOrNull()?.trim().orEmpty()
            .ifEmpty { problem.severity.label }
        val meta = "${problem.severity.label} · ${problem.attemptLabel} · ${shortMaster(problem.masterHost)}"

        val notif = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(reason)
            .setSubText(meta)
            .setTicker("$title: $reason")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText("$reason\n\n$meta")
            )
            .setGroup(GROUP_ALERTS)
            .setWhen(
                if (problem.lastStateChangeEpochSec > 0) problem.lastStateChangeEpochSec * 1000L
                else System.currentTimeMillis()
            )
            .setShowWhen(true)
            .setAutoCancel(true)
            .setPriority(
                if (problem.severity == Severity.DOWN || problem.severity == Severity.CRITICAL)
                    NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pi)
            .addAction(0, "ACK", actionIntent(NotificationActionReceiver.ACTION_ACK, 1))
            .addAction(0, "Mute 1h", actionIntent(NotificationActionReceiver.ACTION_MUTE_1H, 2))
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notif)
    }

    fun notifyActionFailed(title: String, error: String) {
        if (!hasPermission()) return
        val notif = NotificationCompat.Builder(context, CH_WARNING)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(error)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ACTION_FAILED_ID, notif)
    }

    fun notifyMasterUnreachable(masterHost: String, error: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, masterHost.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CH_CRITICAL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("MASTER UNREACHABLE · $masterHost")
            .setContentText(error)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(("master_down_$masterHost").hashCode(), notif)
    }

    companion object {
        const val CH_FOREGROUND = "nagstamon_fg"
        const val CH_CRITICAL = "alerts_crit_down"
        const val CH_WARNING = "alerts_warning"
        const val CH_UNKNOWN = "alerts_unknown"
        const val EXTRA_PROBLEM_KEY = "problem_key"
        const val FG_NOTIF_ID = 1001
        const val SUMMARY_ID = 1002
        const val ACTION_FAILED_ID = 1003
        const val GROUP_ALERTS = "nagstamon_alerts"
    }
}
