package io.github.genetzhs.icingamonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.AckOptions
import io.github.genetzhs.icingamonitor.domain.DowntimeOptions
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.ui.theme.CinematicColors

private val DialogBg = Color(0xFF141222)

@Composable
private fun dialogFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CinematicColors.VioletHi,
    unfocusedBorderColor = Color(0x33FFFFFF),
    focusedTextColor = CinematicColors.TextPrimary,
    unfocusedTextColor = CinematicColors.TextPrimary,
    focusedLabelColor = CinematicColors.VioletHi,
    unfocusedLabelColor = CinematicColors.TextMuted,
    cursorColor = CinematicColors.VioletHi
)

@Composable
private fun OptionSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, color = CinematicColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = CinematicColors.TextMuted, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = CinematicColors.Violet)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceChips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(label, fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color(0x14FFFFFF),
                    labelColor = CinematicColors.TextMuted,
                    selectedContainerColor = Color(0x3D8B5CF6),
                    selectedLabelColor = CinematicColors.TextPrimary
                )
            )
        }
    }
}

private fun durationLabel(minutes: Int, h: String, m: String, d: String): String = when {
    minutes % 1440 == 0 -> "${minutes / 1440}$d"
    minutes % 60 == 0 -> "${minutes / 60}$h"
    else -> "$minutes$m"
}

@Composable
fun AckDialog(problem: IcingaProblem, onDismiss: () -> Unit, onConfirm: (AckOptions) -> Unit) {
    var comment by remember { mutableStateOf("") }
    var sticky by remember { mutableStateOf(false) }
    var notify by remember { mutableStateOf(false) }
    var expire by remember { mutableStateOf<Int?>(null) }
    val h = stringResource(R.string.unit_hours_short)
    val m = stringResource(R.string.unit_minutes_short)
    val d = stringResource(R.string.unit_days_short)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogBg,
        title = {
            Column {
                Text(stringResource(R.string.ack_dialog_title), color = CinematicColors.TextPrimary, fontWeight = FontWeight.Bold)
                Text(
                    if (problem.isHostProblem) problem.hostName else "${problem.hostName} · ${problem.serviceName}",
                    color = CinematicColors.TextMuted, fontSize = 12.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = comment, onValueChange = { comment = it },
                    label = { Text(stringResource(R.string.action_comment)) },
                    placeholder = { Text(stringResource(R.string.ack_comment_hint), color = CinematicColors.TextFaint) },
                    shape = RoundedCornerShape(12.dp), colors = dialogFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                OptionSwitch(stringResource(R.string.ack_sticky_title), stringResource(R.string.ack_sticky_subtitle), sticky) { sticky = it }
                OptionSwitch(stringResource(R.string.ack_notify_title), stringResource(R.string.ack_notify_subtitle), notify) { notify = it }
                Text(stringResource(R.string.ack_expire_title), color = CinematicColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                ChoiceChips(
                    listOf<Int?>(null, 60, 240, 1440, 10080).map { it to (it?.let { v -> durationLabel(v, h, m, d) } ?: stringResource(R.string.ack_expire_never)) },
                    expire
                ) { expire = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(AckOptions(comment.trim(), sticky, notify, expire)) }) {
                Text(stringResource(R.string.monitor_action_ack), color = CinematicColors.Sky, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = CinematicColors.TextMuted) }
        }
    )
}

@Composable
fun DowntimeDialog(problem: IcingaProblem, onDismiss: () -> Unit, onConfirm: (DowntimeOptions) -> Unit) {
    var minutes by remember { mutableStateOf(60) }
    var customHours by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    var includeServices by remember { mutableStateOf(true) }
    val h = stringResource(R.string.unit_hours_short)
    val m = stringResource(R.string.unit_minutes_short)
    val d = stringResource(R.string.unit_days_short)
    val custom = customHours.toDoubleOrNull()?.takeIf { it > 0 && it <= 24 * 30 }
    val effective = custom?.let { (it * 60).toInt().coerceAtLeast(1) } ?: minutes

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogBg,
        title = {
            Column {
                Text(stringResource(R.string.downtime_dialog_title), color = CinematicColors.TextPrimary, fontWeight = FontWeight.Bold)
                Text(
                    if (problem.isHostProblem) problem.hostName else "${problem.hostName} · ${problem.serviceName}",
                    color = CinematicColors.TextMuted, fontSize = 12.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.downtime_duration_title), color = CinematicColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                ChoiceChips(
                    listOf(30, 60, 120, 240, 480, 1440).map { it to durationLabel(it, h, m, d) },
                    if (custom != null) -1 else minutes
                ) { minutes = it; customHours = "" }
                OutlinedTextField(
                    value = customHours,
                    onValueChange = { v -> customHours = v.filter { it.isDigit() || it == '.' || it == ',' }.replace(',', '.').take(5) },
                    label = { Text(stringResource(R.string.downtime_custom_hours)) },
                    isError = customHours.isNotEmpty() && custom == null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp), colors = dialogFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = comment, onValueChange = { comment = it },
                    label = { Text(stringResource(R.string.action_comment)) },
                    placeholder = { Text(stringResource(R.string.downtime_comment_hint), color = CinematicColors.TextFaint) },
                    shape = RoundedCornerShape(12.dp), colors = dialogFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                if (problem.isHostProblem) {
                    OptionSwitch(
                        stringResource(R.string.downtime_services_title),
                        stringResource(R.string.downtime_services_subtitle),
                        includeServices
                    ) { includeServices = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = customHours.isEmpty() || custom != null,
                onClick = { onConfirm(DowntimeOptions(effective, comment.trim(), includeServices)) }
            ) {
                Text(stringResource(R.string.downtime_confirm, durationLabel(effective, h, m, d)), color = CinematicColors.Warn, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = CinematicColors.TextMuted) }
        }
    )
}
