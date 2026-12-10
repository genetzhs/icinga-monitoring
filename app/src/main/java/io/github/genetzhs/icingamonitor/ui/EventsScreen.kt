package io.github.genetzhs.icingamonitor.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.AlertEvent
import io.github.genetzhs.icingamonitor.domain.EventType
import io.github.genetzhs.icingamonitor.ui.theme.CinematicColors
import io.github.genetzhs.icingamonitor.ui.theme.EaseOutStrong
import io.github.genetzhs.icingamonitor.ui.theme.GlassSurface
import io.github.genetzhs.icingamonitor.ui.theme.tactileClickable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class EventFilter(val labelRes: Int) {
    ALL(R.string.events_filter_all),
    PROBLEMS(R.string.events_filter_problems),
    RECOVERED(R.string.events_filter_recovered),
    MASTERS(R.string.events_filter_masters)
}

/** A single row in the feed: either one event or a burst of same-type events at the same poll. */
private data class FeedItem(
    val id: String,
    val type: EventType,
    val ts: Long,
    val events: List<AlertEvent>,
    val downForSec: Long? = null
)

private data class DayGroup(val key: Long, val label: String, val items: List<FeedItem>)

private fun locale(): Locale = Locale.getDefault()

@Composable
fun EventsScreen(
    events: List<AlertEvent>,
    onClearEvents: () -> Unit
) {
    var filter by rememberSaveable { mutableStateOf(EventFilter.ALL) }
    var confirmClear by remember { mutableStateOf(false) }
    val context = LocalContext.current

    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Color(0xFF141222),
            title = { Text(stringResource(R.string.events_clear_title), color = CinematicColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text(pluralStringResource(R.plurals.events_clear_message, events.size, events.size), color = CinematicColors.TextMuted) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirmClear = false; onClearEvents() }) {
                    Text(stringResource(R.string.events_delete), color = CinematicColors.Crit, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.events_cancel), color = CinematicColors.TextMuted)
                }
            }
        )
    }

    val counts = remember(events) {
        Triple(
            events.count { it.type == EventType.NEW },
            events.count { it.type == EventType.CLEARED },
            events.count { it.type == EventType.MASTER_DOWN || it.type == EventType.MASTER_UP }
        )
    }
    val groups = remember(events, filter, context) { buildGroups(context, events, filter) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.events_header_kicker, events.size), color = CinematicColors.VioletHi, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text(stringResource(R.string.events_title), color = CinematicColors.TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
                    events.firstOrNull()?.let {
                        Text(stringResource(R.string.events_last, relative(context, it.timestampEpochSec)), color = CinematicColors.TextMuted, fontSize = 12.sp)
                    }
                }
                if (events.isNotEmpty()) {
                    GlassSurface(
                        modifier = Modifier.size(42.dp).tactileClickable(pressedScale = 0.94f) { confirmClear = true },
                        cornerRadius = 14.dp
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.events_clear_cd), tint = CinematicColors.TextMuted, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
        }

        // Summary stat tiles
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(stringResource(R.string.events_filter_problems), counts.first, CinematicColors.Crit, Modifier.weight(1f))
                StatTile(stringResource(R.string.events_filter_recovered), counts.second, CinematicColors.Mint, Modifier.weight(1f))
                StatTile(stringResource(R.string.events_filter_masters), counts.third, CinematicColors.Sky, Modifier.weight(1f))
            }
        }

        // Filter chips
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EventFilter.entries.forEach { f ->
                    Chip(stringResource(f.labelRes), filter == f) { filter = f }
                }
            }
        }

        if (groups.isEmpty()) {
            item {
                GlassSurface(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = CinematicColors.TextMuted, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.events_empty_title), color = CinematicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.events_empty_body), color = CinematicColors.TextMuted, fontSize = 12.sp)
                    }
                }
            }
        }

        groups.forEach { group ->
            item(key = "day_${group.key}") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp, start = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(group.label.uppercase(locale()), color = CinematicColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f).height(1.dp).background(Color(0x14FFFFFF)))
                    Spacer(Modifier.width(10.dp))
                    Text("${group.items.sumOf { it.events.size }}", color = CinematicColors.TextFaint, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
            items(group.items, key = { it.id }) { fi ->
                val idx = group.items.indexOf(fi)
                TimelineRow(item = fi, next = group.items.getOrNull(idx + 1))
            }
            item(key = "gap_${group.key}") { Spacer(Modifier.height(14.dp)) }
        }
    }
}

// ───────────────────────────── grouping ─────────────────────────────

private fun buildGroups(context: Context, events: List<AlertEvent>, filter: EventFilter): List<DayGroup> {
    val filtered = events.filter {
        when (filter) {
            EventFilter.ALL -> true
            EventFilter.PROBLEMS -> it.type == EventType.NEW
            EventFilter.RECOVERED -> it.type == EventType.CLEARED
            EventFilter.MASTERS -> it.type == EventType.MASTER_DOWN || it.type == EventType.MASTER_UP
        }
    }.sortedByDescending { it.timestampEpochSec }

    // Collapse bursts: same type within the same poll (≤ 30s apart)
    val feed = mutableListOf<FeedItem>()
    var bucket = mutableListOf<AlertEvent>()
    fun flush() {
        if (bucket.isEmpty()) return
        val first = bucket.first()
        val downFor = if (bucket.size == 1 && first.type == EventType.CLEARED) {
            events.firstOrNull {
                it.type == EventType.NEW && it.title == first.title && it.timestampEpochSec < first.timestampEpochSec
            }?.let { first.timestampEpochSec - it.timestampEpochSec }
        } else if (bucket.size == 1 && first.type == EventType.MASTER_UP) {
            events.firstOrNull {
                it.type == EventType.MASTER_DOWN && it.title == first.title && it.timestampEpochSec < first.timestampEpochSec
            }?.let { first.timestampEpochSec - it.timestampEpochSec }
        } else null
        feed += FeedItem(first.id, first.type, first.timestampEpochSec, bucket.toList(), downFor)
        bucket = mutableListOf()
    }
    for (e in filtered) {
        val head = bucket.firstOrNull()
        if (head != null && (head.type != e.type || head.timestampEpochSec - e.timestampEpochSec > 30)) flush()
        bucket += e
    }
    flush()

    return feed.groupBy { dayStart(it.ts) }
        .toSortedMap(compareByDescending { it })
        .map { (k, list) -> DayGroup(k, dayLabel(context, k), list) }
}

private fun dayStart(epochSec: Long): Long {
    val c = Calendar.getInstance().apply {
        timeInMillis = epochSec * 1000L
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    return c.timeInMillis
}

private fun dayLabel(context: Context, key: Long): String {
    val today = dayStart(System.currentTimeMillis() / 1000L)
    val yesterday = today - 24 * 3600 * 1000L
    return when (key) {
        today -> context.getString(R.string.events_today)
        yesterday -> context.getString(R.string.events_yesterday)
        else -> SimpleDateFormat("EEE, d MMM", locale()).format(Date(key))
    }
}

private fun timeOf(epochSec: Long): String =
    SimpleDateFormat("HH:mm", locale()).format(Date(epochSec * 1000L))

private fun relative(context: Context, epochSec: Long): String {
    val d = (System.currentTimeMillis() / 1000L - epochSec).coerceAtLeast(0)
    return when {
        d < 60 -> context.getString(R.string.events_just_now)
        d < 3600 -> context.getString(R.string.events_ago_minutes, d / 60)
        d < 86400 -> context.getString(R.string.events_ago_hours_minutes, d / 3600, (d % 3600) / 60)
        else -> SimpleDateFormat("d MMM, HH:mm", locale()).format(Date(epochSec * 1000L))
    }
}

private fun dur(context: Context, sec: Long): String {
    val m = sec / 60
    val h = m / 60
    return when {
        sec < 60 -> context.getString(R.string.events_dur_seconds, sec)
        m < 60 -> context.getString(R.string.events_dur_minutes, m)
        h < 24 -> context.getString(R.string.events_dur_hours_minutes, h, m % 60)
        else -> context.getString(R.string.events_dur_days_hours, h / 24, h % 24)
    }
}

// ───────────────────────────── rows ─────────────────────────────

private data class Look(val icon: ImageVector, val color: Color, val verb: String)

private fun look(context: Context, type: EventType, sev: String): Look = when (type) {
    EventType.NEW -> Look(
        Icons.Rounded.ArrowDownward,
        when (sev) { "WARNING" -> CinematicColors.Warn; "UNKNOWN" -> CinematicColors.Unkn; else -> CinematicColors.Crit },
        sev
    )
    EventType.CLEARED -> Look(Icons.Rounded.ArrowUpward, CinematicColors.Mint, context.getString(R.string.events_verb_recovered))
    EventType.MASTER_DOWN -> Look(Icons.Rounded.CloudOff, CinematicColors.Down, context.getString(R.string.events_verb_master_offline))
    EventType.MASTER_UP -> Look(Icons.Rounded.CloudDone, CinematicColors.Sky, context.getString(R.string.events_verb_master_online))
}

@Composable
private fun TimelineRow(item: FeedItem, next: FeedItem?) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val first = item.events.first()
    val lk = look(context, item.type, first.severityLabel)
    val nextColor = next?.let { look(context, it.type, it.events.first().severityLabel).color } ?: lk.color
    val isBurst = item.events.size > 1

    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // Icon tile + gradient connector
        Column(modifier = Modifier.width(40.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(lk.color.copy(alpha = 0.16f))
                    .border(1.dp, lk.color.copy(alpha = 0.30f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(lk.icon, contentDescription = null, tint = lk.color, modifier = Modifier.size(18.dp))
                if (isBurst) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 0.dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(lk.color),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${item.events.size}", color = Color(0xFF0B0C12), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            if (next != null) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .width(2.dp)
                        .weight(1f)
                        .heightIn(min = 14.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Brush.verticalGradient(listOf(lk.color.copy(alpha = 0.45f), nextColor.copy(alpha = 0.15f))))
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .tactileClickable(enabled = isBurst || first.subtitle.length > 60, pressedScale = 0.985f) { expanded = !expanded }
                .padding(top = 2.dp, bottom = if (next != null) 18.dp else 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isBurst) "${item.events.size} × ${lk.verb.lowercase(locale())}" else first.title.substringBefore(" ! "),
                    color = CinematicColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (item.events.any { it.notified }) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Rounded.NotificationsActive,
                        contentDescription = stringResource(R.string.events_notified_cd),
                        tint = CinematicColors.VioletHi,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(timeOf(item.ts), color = CinematicColors.TextMuted, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = detailLine(context, item, lk),
                color = lk.color.copy(alpha = 0.92f),
                fontSize = 12.5.sp,
                maxLines = if (expanded) 6 else 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = first.masterHost.substringBefore('.') + if (isBurst) stringResource(R.string.events_tap_for_list) else "",
                color = CinematicColors.TextFaint,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 2.dp)
            )

            AnimatedVisibility(
                visible = expanded && isBurst,
                enter = expandVertically(tween(220, easing = EaseOutStrong)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
            ) {
                GlassSurface(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), cornerRadius = 14.dp) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        item.events.forEach { e ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(5.dp).clip(CircleShape).background(lk.color))
                                Spacer(Modifier.width(8.dp))
                                Text(e.title, color = CinematicColors.TextPrimary, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun detailLine(context: Context, item: FeedItem, lk: Look): String {
    val first = item.events.first()
    return when (item.type) {
        EventType.NEW ->
            if (item.events.size > 1) item.events.joinToString(", ") { it.title.substringBefore(" ! ") }
            else "${first.title.substringAfter(" ! ", "")} · ${first.subtitle}".trimStart(' ', '·')
        EventType.CLEARED ->
            if (item.events.size > 1) item.events.joinToString(", ") { it.title.substringBefore(" ! ") }
            else first.title.substringAfter(" ! ", "") + (item.downForSec?.let { context.getString(R.string.events_recovered_after, dur(context, it)) } ?: context.getString(R.string.events_recovered))
        EventType.MASTER_DOWN -> "${lk.verb} · ${first.subtitle}"
        EventType.MASTER_UP -> lk.verb + (item.downForSec?.let { context.getString(R.string.events_was_down_for, dur(context, it)) } ?: "")
    }
}

@Composable
private fun StatTile(label: String, value: Int, color: Color, modifier: Modifier) {
    GlassSurface(modifier = modifier, cornerRadius = 18.dp) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
            Text("$value", color = color, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
            Text(label, color = CinematicColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (active) Color(0x388B5CF6) else Color(0x0DFFFFFF), tween(200), label = "chipBg")
    val border by animateColorAsState(if (active) Color(0x80B79CFF) else Color(0x1AFFFFFF), tween(200), label = "chipBorder")
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .tactileClickable(pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(text, color = if (active) Color.White else CinematicColors.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
