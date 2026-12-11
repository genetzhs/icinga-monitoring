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
import io.github.genetzhs.icingamonitor.PulseApp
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
            val app = context.applicationContext as? PulseApp ?: return
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, NagstamonWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val snap = app.repository.snapshot.value
            val all = app.settingsStore.masters.value.filter { it.enabled }
            fun critFor(ids: Set<String>) = snap.problems.count {
                it.masterId in ids && it.isHard && !it.isAcknowledged && !it.inDowntime &&
                    (it.severity == Severity.CRITICAL || it.severity == Severity.DOWN)
            }
            fun anyDown(ids: Set<String>) = ids.any { snap.masterStatuses[it]?.isReachable == false }
            // Up to three slots; with more masters the third one aggregates the rest as "+N".
            data class Slot(val slotId: Int, val countId: Int, val labelId: Int, val label: String?, val ids: Set<String>)
            val shown = if (all.size > 3) all.take(2) else all
            val rest = all.drop(shown.size)
            val layoutIds = listOf(
                Triple(R.id.widget_slot_1, R.id.widget_count_1, R.id.widget_label_1),
                Triple(R.id.widget_slot_2, R.id.widget_count_2, R.id.widget_label_2),
                Triple(R.id.widget_slot_3, R.id.widget_count_3, R.id.widget_label_3)
            )
            val slots = layoutIds.mapIndexed { i, (slot, count, label) ->
                val m = shown.getOrNull(i)
                when {
                    m != null -> Slot(slot, count, label, m.host.substringBefore('.'), setOf(m.id))
                    i == 2 && rest.isNotEmpty() -> Slot(slot, count, label, "+${rest.size}", rest.map { it.id }.toSet())
                    else -> Slot(slot, count, label, null, emptySet())
                }
            }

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
                for (slot in slots) {
                    // Slot 1 stays visible (shows "—") so an empty widget still has content.
                    val visible = slot.label != null || slot.slotId == R.id.widget_slot_1
                    rv.setViewVisibility(slot.slotId, if (visible) android.view.View.VISIBLE else android.view.View.GONE)
                    if (!visible) continue
                    val crit = critFor(slot.ids)
                    val down = anyDown(slot.ids)
                    rv.setTextViewText(slot.labelId, slot.label ?: "—")
                    rv.setTextViewText(slot.countId, if (down) "!" else "$crit")
                    rv.setTextColor(slot.countId, Color.parseColor(if (down || crit > 0) "#F43F5E" else "#45E3A5"))
                }
                mgr.updateAppWidget(id, rv)
            }
        }
    }
}
