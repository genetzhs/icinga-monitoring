package io.github.genetzhs.icingamonitor.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.MainActivity
import io.github.genetzhs.icingamonitor.NagstamonApp
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.Severity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NagstamonWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateAll(context)
    }

    companion object {
        fun updateAll(context: Context) {
            val app = context.applicationContext as? NagstamonApp ?: return
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, NagstamonWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val snap = app.repository.snapshot.value
            val masters = app.settingsStore.masters.value.take(2)
            fun critFor(id: String?) = snap.problems.count {
                it.masterId == id && it.isHard && !it.isAcknowledged && !it.inDowntime &&
                    (it.severity == Severity.CRITICAL || it.severity == Severity.DOWN)
            }
            fun isDown(id: String?) = id != null && snap.masterStatuses[id]?.isReachable == false
            val slots = listOf(
                Triple(R.id.widget_count_1, R.id.widget_label_1, masters.getOrNull(0)),
                Triple(R.id.widget_count_2, R.id.widget_label_2, masters.getOrNull(1))
            )

            val res = LocaleHelper.localized(context)
            val syncStr = if (snap.lastPollEpochSec > 0L) {
                res.getString(
                    R.string.widget_synced,
                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snap.lastPollEpochSec * 1000L))
                )
            } else {
                res.getString(R.string.widget_tap_to_sync)
            }

            val pi = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (id in ids) {
                val rv = RemoteViews(context.packageName, R.layout.widget_nagstamon)
                rv.setOnClickPendingIntent(R.id.widget_root, pi)
                rv.setTextViewText(R.id.widget_sync, syncStr)
                for ((countId, labelId, m) in slots) {
                    val crit = critFor(m?.id)
                    val down = isDown(m?.id)
                    rv.setTextViewText(labelId, m?.host?.substringBefore('.') ?: "—")
                    rv.setTextViewText(countId, if (down) "!" else "$crit")
                    rv.setTextColor(countId, Color.parseColor(if (down || crit > 0) "#F43F5E" else "#45E3A5"))
                }
                mgr.updateAppWidget(id, rv)
            }
        }
    }
}
