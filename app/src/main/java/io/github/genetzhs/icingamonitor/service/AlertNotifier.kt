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
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.MainActivity
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.Severity

class AlertNotifier(private val context: Context) {

    init {
        ensureChannels()
    }

    /** Resources in the user's chosen in-app language (the app context keeps its startup locale). */
    private fun loc(): Context = LocaleHelper.localized(context)

    private fun ensureChannels() {
        val res = loc()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val fgChannel = NotificationChannel(
            CH_FOREGROUND,
            res.getString(R.string.notif_ch_fg_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = res.getString(R.string.notif_ch_fg_desc)
            setShowBadge(false)
        }

        val critChannel = NotificationChannel(
            CH_CRITICAL,
            res.getString(R.string.notif_ch_crit_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = res.getString(R.string.notif_ch_crit_desc)
            enableVibration(true)
        }

        val warnChannel = NotificationChannel(
            CH_WARNING,
            res.getString(R.string.notif_ch_warn_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = res.getString(R.string.notif_ch_warn_desc)
        }

        val unknChannel = NotificationChannel(
            CH_UNKNOWN,
            res.getString(R.string.notif_ch_unkn_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = res.getString(R.string.notif_ch_unkn_desc)
        }

        nm.createNotificationChannels(listOf(fgChannel, critChannel, warnChannel, unknChannel))
    }

    fun buildForegroundNotification(summary: String, title: String? = null): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CH_FOREGROUND)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title ?: loc().getString(R.string.notif_fg_title_default))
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

    fun notifyProblems(problems: List<IcingaProblem>, canAck: (String) -> Boolean = { true }) {
        if (problems.isEmpty()) return
        problems.forEach { notifyProblem(it, canAck(it.masterId)) }
        if (problems.size < 2) return

        val anyCrit = problems.any { it.severity == Severity.CRITICAL || it.severity == Severity.DOWN }
        val res = loc()
        val newAlerts = res.resources.getQuantityString(R.plurals.notif_new_alerts, problems.size, problems.size)
        val inbox = NotificationCompat.InboxStyle()
        problems.take(6).forEach { p ->
            inbox.addLine("${severityEmoji(p.severity)} ${p.hostName} — ${p.serviceName}")
        }
        if (problems.size > 6) inbox.addLine(
            res.resources.getQuantityString(R.plurals.notif_more_count, problems.size - 6, problems.size - 6)
        )
        inbox.setSummaryText(newAlerts)

        val summary = NotificationCompat.Builder(context, if (anyCrit) CH_CRITICAL else CH_WARNING)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(newAlerts)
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

    fun notifyProblem(problem: IcingaProblem, canAck: Boolean = true) {
        if (!hasPermission()) return

        val channel = when (problem.severity) {
            Severity.DOWN, Severity.CRITICAL -> CH_CRITICAL
            Severity.WARNING -> CH_WARNING
            Severity.UNKNOWN -> CH_UNKNOWN
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PROBLEM_KEY, problem.key)
            data = problemUri(problem.key, "open")
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val res = loc()
        fun actionIntent(action: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, NotificationActionReceiver::class.java).apply {
                this.action = action
                data = problemUri(problem.key, action.substringAfterLast('.'))
                putExtra(EXTRA_PROBLEM_KEY, problem.key)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val what = if (problem.isHostProblem) "Host ${problem.stateLabel}" else problem.serviceName
        val title = "${severityEmoji(problem.severity)} ${problem.hostName} — $what"
        val reason = problem.output.lineSequence().firstOrNull()?.trim().orEmpty()
            .ifEmpty { problem.stateLabel }
        val meta = "${problem.stateLabel} · ${problem.attemptLabel} · ${shortMaster(problem.masterHost)}"

        val builder = NotificationCompat.Builder(context, channel)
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
        // Hidden when the API user lacks actions/acknowledge-problem
        if (canAck) builder.addAction(0, res.getString(R.string.notif_action_ack), actionIntent(NotificationActionReceiver.ACTION_ACK))
        builder.addAction(0, res.getString(R.string.notif_action_mute_1h), actionIntent(NotificationActionReceiver.ACTION_MUTE_1H))

        NotificationManagerCompat.from(context).notify(problem.key, PROBLEM_NOTIF_ID, builder.build())
    }

    fun cancelProblem(key: String) {
        NotificationManagerCompat.from(context).cancel(key, PROBLEM_NOTIF_ID)
    }

    private fun problemUri(key: String, kind: String): android.net.Uri =
        android.net.Uri.Builder().scheme("icingapulse").authority(kind).appendPath(key).build()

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
        if (!hasPermission()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CH_CRITICAL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(loc().getString(R.string.notif_master_unreachable_title, masterHost))
            .setContentText(error)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify("master_down_$masterHost", MASTER_NOTIF_ID, notif)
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
        /** Per-problem notifications are identified by tag (the problem key) with this fixed id. */
        const val PROBLEM_NOTIF_ID = 2000
        const val MASTER_NOTIF_ID = 2001
        const val GROUP_ALERTS = "nagstamon_alerts"
    }
}
