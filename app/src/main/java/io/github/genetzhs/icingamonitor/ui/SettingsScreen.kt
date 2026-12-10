package io.github.genetzhs.icingamonitor.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.AlertSettings
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterCredentials
import io.github.genetzhs.icingamonitor.service.AlertNotifier
import io.github.genetzhs.icingamonitor.ui.theme.CinematicColors
import io.github.genetzhs.icingamonitor.ui.theme.EaseOutStrong
import io.github.genetzhs.icingamonitor.ui.theme.GlassSurface
import io.github.genetzhs.icingamonitor.ui.theme.tactileClickable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MonitorUiState,
    testResults: Map<String, String>,
    getCredentials: (String) -> MasterCredentials,
    onSaveMaster: (MasterConfig, MasterCredentials) -> Unit,
    onTestMaster: (MasterConfig, MasterCredentials) -> Unit,
    onFetchFingerprint: (MasterConfig, (String) -> Unit) -> Unit,
    onUpdateSettings: (AlertSettings) -> Unit,
    onTestNotification: () -> Unit,
    onExportBackup: (String) -> String,
    backupNeedsPassword: (String) -> Boolean,
    onImportBackup: (String, String) -> Unit
) {
    var editingMaster by remember { mutableStateOf<MasterConfig?>(null) }
    var regexOpen by remember { mutableStateOf(false) }
    var relayOpen by remember { mutableStateOf(false) }
    val cfg = state.alertSettings
    val context = LocalContext.current

    var showExportDialog by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var pendingImport by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(onExportBackup(exportPassword).toByteArray()) }
        }
        exportPassword = ""
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
            if (backupNeedsPassword(raw)) pendingImport = raw else onImportBackup(raw, "")
        }
    }

    if (showExportDialog) {
        BackupPasswordDialog(
            title = stringResource(R.string.settings_backup_export_title),
            message = stringResource(R.string.settings_backup_export_message),
            confirm = true,
            onDismiss = { showExportDialog = false },
            onConfirm = { pw ->
                exportPassword = pw
                showExportDialog = false
                exportLauncher.launch("icinga-pulse-backup.json")
            }
        )
    }
    pendingImport?.let { raw ->
        BackupPasswordDialog(
            title = stringResource(R.string.settings_backup_import_title),
            message = stringResource(R.string.settings_backup_import_message),
            confirm = false,
            onDismiss = { pendingImport = null },
            onConfirm = { pw -> pendingImport = null; onImportBackup(raw, pw) }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(top = 6.dp, start = 2.dp)) {
                Text(stringResource(R.string.settings_eyebrow), color = CinematicColors.VioletHi, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(stringResource(R.string.settings_title), color = CinematicColors.TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
                Text(
                    text = summaryLine(cfg),
                    color = CinematicColors.TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        // ── Masters ─────────────────────────────────────────────
        item {
            Group(stringResource(R.string.settings_group_masters)) {
                state.masters.forEachIndexed { idx, m ->
                    val st = state.masterStatuses[m.id]
                    val creds = getCredentials(m.id)
                    val ok = st?.isReachable == true
                    val dotColor = when {
                        state.isDemo -> CinematicColors.Mint
                        creds.username.isBlank() -> CinematicColors.Warn
                        st == null -> CinematicColors.TextFaint
                        ok -> CinematicColors.Mint
                        else -> CinematicColors.Crit
                    }
                    val sub = when {
                        state.isDemo -> "demo · ${st?.latencyMs ?: 0} ms · TLS pinned"
                        creds.username.isBlank() -> stringResource(R.string.settings_master_missing_credentials)
                        st == null -> stringResource(R.string.settings_master_waiting_poll, creds.username)
                        ok -> stringResource(R.string.settings_master_reachable, creds.username, st.latencyMs)
                        else -> st.error ?: stringResource(R.string.settings_master_unreachable)
                    }
                    SettingRow(
                        icon = Icons.Rounded.Dns,
                        tint = dotColor,
                        title = m.host,
                        subtitle = sub,
                        subtitleColor = if (!ok && st != null) CinematicColors.Crit else CinematicColors.TextMuted,
                        onClick = { editingMaster = m }
                    ) {
                        StatusDot(dotColor)
                        Spacer(Modifier.width(6.dp))
                        Chevron()
                    }
                    if (idx < state.masters.lastIndex) Divider()
                }
            }
        }

        // ── Notifications ───────────────────────────────────────
        item {
            Group(stringResource(R.string.settings_group_notifications)) {
                ToggleRow(Icons.Rounded.ErrorOutline, CinematicColors.Crit, stringResource(R.string.settings_notify_critical_title), stringResource(R.string.settings_notify_critical_subtitle), cfg.notifyCriticalDown) {
                    onUpdateSettings(cfg.copy(notifyCriticalDown = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.WarningAmber, CinematicColors.Warn, stringResource(R.string.settings_notify_warning_title), stringResource(R.string.settings_notify_warning_subtitle), cfg.notifyWarning) {
                    onUpdateSettings(cfg.copy(notifyWarning = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.HelpOutline, CinematicColors.Unkn, stringResource(R.string.settings_notify_unknown_title), stringResource(R.string.settings_notify_unknown_subtitle), cfg.notifyUnknown) {
                    onUpdateSettings(cfg.copy(notifyUnknown = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.Bedtime, CinematicColors.Sky, stringResource(R.string.settings_quiet_hours_title), stringResource(R.string.settings_quiet_hours_subtitle), cfg.quietHoursEnabled) {
                    onUpdateSettings(cfg.copy(quietHoursEnabled = it))
                }
                Divider()
                SettingRow(Icons.Rounded.MusicNote, CinematicColors.Magenta, stringResource(R.string.settings_critical_sound_title), stringResource(R.string.settings_critical_sound_subtitle), onClick = {
                    context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        putExtra(Settings.EXTRA_CHANNEL_ID, AlertNotifier.CH_CRITICAL)
                    })
                }) { Chevron() }
                Divider()
                SettingRow(Icons.Rounded.NotificationsActive, CinematicColors.VioletHi, stringResource(R.string.settings_test_notification_title), stringResource(R.string.settings_test_notification_subtitle), onClick = onTestNotification) {
                    PillButton(stringResource(R.string.settings_send), onClick = onTestNotification)
                }
            }
        }

        // ── Noise control ───────────────────────────────────────
        item {
            Group(stringResource(R.string.settings_group_noise)) {
                ChoiceRow(Icons.Rounded.HourglassBottom, CinematicColors.Warn, stringResource(R.string.settings_min_duration_title), stringResource(R.string.settings_min_duration_subtitle),
                    options = listOf(0 to "0'", 5 to "5'", 10 to "10'", 15 to "15'"), selected = cfg.minDurationMinutes) {
                    onUpdateSettings(cfg.copy(minDurationMinutes = it))
                }
                Divider()
                ChoiceRow(Icons.Rounded.Layers, CinematicColors.Sky, stringResource(R.string.settings_confirmation_title), stringResource(R.string.settings_confirmation_subtitle),
                    options = listOf(1, 2, 3).map { it to pluralStringResource(R.plurals.settings_polls_count, it, it) }, selected = cfg.confirmationPolls) {
                    onUpdateSettings(cfg.copy(confirmationPolls = it))
                }
                Divider()
                ChoiceRow(Icons.Rounded.Repeat, CinematicColors.Magenta, stringResource(R.string.settings_reminder_title), stringResource(R.string.settings_reminder_subtitle),
                    options = listOf(0 to stringResource(R.string.settings_option_off), 30 to "30'", 60 to stringResource(R.string.settings_option_1h)), selected = cfg.escalationMinutes) {
                    onUpdateSettings(cfg.copy(escalationMinutes = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.Waves, CinematicColors.Unkn, stringResource(R.string.settings_ignore_flapping_title), stringResource(R.string.settings_ignore_flapping_subtitle), cfg.ignoreFlapping) {
                    onUpdateSettings(cfg.copy(ignoreFlapping = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.ShowChart, CinematicColors.TextMuted, stringResource(R.string.settings_soft_states_title), stringResource(R.string.settings_soft_states_subtitle), cfg.includeSoftStates) {
                    onUpdateSettings(cfg.copy(includeSoftStates = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.VerifiedUser, CinematicColors.Mint, stringResource(R.string.settings_ignore_ack_title), stringResource(R.string.settings_ignore_ack_subtitle), cfg.ignoreAckAndDowntime) {
                    onUpdateSettings(cfg.copy(ignoreAckAndDowntime = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.AccountTree, CinematicColors.TextMuted, stringResource(R.string.settings_notify_unreachable_title), stringResource(R.string.settings_notify_unreachable_subtitle), cfg.notifyUnreachable) {
                    onUpdateSettings(cfg.copy(notifyUnreachable = it))
                }
                Divider()
                SettingRow(Icons.Rounded.FilterAlt, CinematicColors.VioletHi, stringResource(R.string.settings_exclusions_title),
                    cfg.exclusionRegex.ifBlank { stringResource(R.string.settings_exclusions_none) }, subtitleMono = true, onClick = { regexOpen = !regexOpen }) {
                    Chevron(rotated = regexOpen)
                }
                AnimatedVisibility(regexOpen, enter = expandVertically(tween(220, easing = EaseOutStrong)) + fadeIn(), exit = shrinkVertically(tween(160)) + fadeOut()) {
                    var draft by remember(cfg.exclusionRegex) { mutableStateOf(cfg.exclusionRegex) }
                    val valid = draft.isBlank() || runCatching { Regex(draft) }.isSuccess
                    InlineEditor(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = "smart|throttl|procs",
                        error = if (!valid) stringResource(R.string.settings_regex_invalid) else null,
                        canSave = valid && draft != cfg.exclusionRegex,
                        onSave = { onUpdateSettings(cfg.copy(exclusionRegex = draft.trim())); regexOpen = false }
                    )
                }
            }
        }

        // ── Polling ─────────────────────────────────────────────
        item {
            Group(stringResource(R.string.settings_group_polling)) {
                val selected = if (!cfg.useForegroundService) 15 else cfg.pollIntervalMinutes
                ChoiceRow(Icons.Rounded.Timer, CinematicColors.Mint, stringResource(R.string.settings_poll_frequency_title),
                    if (cfg.useForegroundService) stringResource(R.string.settings_poll_foreground_subtitle) else stringResource(R.string.settings_poll_eco_subtitle),
                    options = listOf(1 to "1'", 2 to "2'", 5 to "5'", 15 to stringResource(R.string.settings_option_eco)), selected = selected) { mins ->
                    onUpdateSettings(
                        if (mins == 15) cfg.copy(useForegroundService = false, pollIntervalMinutes = 15)
                        else cfg.copy(useForegroundService = true, pollIntervalMinutes = mins)
                    )
                }
            }
        }

        // ── Language ────────────────────────────────────────────
        item {
            Group(stringResource(R.string.settings_group_language)) {
                val langs = listOf("", "en", "el")
                ChoiceRow(Icons.Rounded.Language, CinematicColors.Sky, stringResource(R.string.settings_app_language), "",
                    options = listOf(0 to stringResource(R.string.settings_language_system), 1 to stringResource(R.string.settings_language_english), 2 to stringResource(R.string.settings_language_greek)),
                    selected = langs.indexOf(cfg.language).coerceAtLeast(0)) { idx ->
                    onUpdateSettings(cfg.copy(language = langs[idx]))
                }
            }
        }

        // ── Security & backup ───────────────────────────────────
        item {
            Group(stringResource(R.string.settings_group_security)) {
                ToggleRow(Icons.Rounded.Fingerprint, CinematicColors.VioletHi, stringResource(R.string.settings_app_lock_title), stringResource(R.string.settings_app_lock_subtitle), cfg.biometricLockEnabled) {
                    onUpdateSettings(cfg.copy(biometricLockEnabled = it))
                }
                Divider()
                SettingRow(Icons.Rounded.Send, CinematicColors.Sky, stringResource(R.string.settings_push_relay_title),
                    cfg.pushRelayUrl.ifBlank { stringResource(R.string.settings_disabled) }, subtitleMono = cfg.pushRelayUrl.isNotBlank(),
                    onClick = { relayOpen = !relayOpen }) { Chevron(rotated = relayOpen) }
                AnimatedVisibility(relayOpen, enter = expandVertically(tween(220, easing = EaseOutStrong)) + fadeIn(), exit = shrinkVertically(tween(160)) + fadeOut()) {
                    var draft by remember(cfg.pushRelayUrl) { mutableStateOf(cfg.pushRelayUrl) }
                    InlineEditor(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = "https://ntfy.sh/your-topic",
                        error = null,
                        canSave = draft != cfg.pushRelayUrl,
                        onSave = { onUpdateSettings(cfg.copy(pushRelayUrl = draft.trim())); relayOpen = false }
                    )
                }
                Divider()
                SettingRow(Icons.Rounded.Backup, CinematicColors.Mint, stringResource(R.string.settings_backup_title), stringResource(R.string.settings_backup_subtitle)) {
                    PillButton(stringResource(R.string.settings_export)) { showExportDialog = true }
                    Spacer(Modifier.width(6.dp))
                    PillButton(stringResource(R.string.settings_import)) { importLauncher.launch(arrayOf("application/json", "*/*")) }
                }
            }
        }

        item {
            Text(
                text = pluralStringResource(R.plurals.settings_footer_masters, state.masters.size, state.masters.size),
                color = CinematicColors.TextFaint,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    editingMaster?.let { master ->
        MasterEditorSheet(
            master = master,
            globalCfg = cfg,
            initialCreds = getCredentials(master.id),
            testResult = testResults[master.id],
            onDismiss = { editingMaster = null },
            onFetchFingerprint = onFetchFingerprint,
            onTest = onTestMaster,
            onSave = { m, c -> onSaveMaster(m, c); editingMaster = null }
        )
    }
}

@Composable
private fun summaryLine(cfg: AlertSettings): String {
    val critical = stringResource(R.string.settings_summary_critical)
    val warning = stringResource(R.string.settings_summary_warning)
    val unknown = stringResource(R.string.settings_summary_unknown)
    val none = stringResource(R.string.settings_summary_none)
    val sev = buildList {
        if (cfg.notifyCriticalDown) add(critical)
        if (cfg.notifyWarning) add(warning)
        if (cfg.notifyUnknown) add(unknown)
    }.ifEmpty { listOf(none) }.joinToString("/")
    val poll = if (cfg.useForegroundService) "${cfg.pollIntervalMinutes}'" else stringResource(R.string.settings_option_eco)
    return stringResource(R.string.settings_summary, sev, poll, cfg.minDurationMinutes)
}

// ───────────────────────────── building blocks ─────────────────────────────

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = java.text.Normalizer.normalize(title.uppercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}"), ""),
            color = CinematicColors.TextMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.6.sp,
            modifier = Modifier.padding(start = 6.dp)
        )
        GlassSurface(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) { content() }
        }
    }
}

@Composable
private fun IconTile(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(tint.copy(alpha = 0.16f))
            .border(1.dp, tint.copy(alpha = 0.22f), RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    subtitleColor: Color = CinematicColors.TextMuted,
    subtitleMono: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val base = Modifier.fillMaxWidth()
    Row(
        modifier = (if (onClick != null) base.tactileClickable(pressedScale = 0.985f, onClick = onClick) else base)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(icon, tint)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = CinematicColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(1.dp))
            Text(
                subtitle,
                color = subtitleColor,
                fontSize = 11.5.sp,
                fontFamily = if (subtitleMono) FontFamily.Monospace else FontFamily.Default,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    SettingRow(icon, if (checked) tint else CinematicColors.TextFaint, title, subtitle, onClick = { onChange(!checked) }) {
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CinematicColors.Violet,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = CinematicColors.TextMuted,
                uncheckedTrackColor = Color(0x1AFFFFFF),
                uncheckedBorderColor = Color(0x22FFFFFF)
            )
        )
    }
}

@Composable
private fun ChoiceRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Column {
        SettingRow(icon, tint, title, subtitle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 60.dp, end = 14.dp, bottom = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x40000000))
                .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(12.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (value, label) ->
                val isSel = value == selected
                val bg by animateColorAsState(if (isSel) tint.copy(alpha = 0.28f) else Color.Transparent, tween(200), label = "segBg")
                val fg by animateColorAsState(if (isSel) Color.White else CinematicColors.TextMuted, tween(200), label = "segFg")
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(bg)
                        .tactileClickable(pressedScale = 0.95f) { onSelect(value) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = fg, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun InlineEditor(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    error: String?,
    canSave: Boolean,
    onSave: () -> Unit
) {
    Column(
        modifier = Modifier.padding(start = 60.dp, end = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            isError = error != null,
            placeholder = { Text(placeholder, fontSize = 12.sp, color = CinematicColors.TextFaint) },
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, color = CinematicColors.TextPrimary),
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error ?: if (canSave) stringResource(R.string.settings_unsaved_changes) else stringResource(R.string.settings_active),
                color = if (error != null) CinematicColors.Crit else CinematicColors.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            if (canSave) PillButton(stringResource(R.string.settings_save), accent = true, onClick = onSave)
        }
    }
}

@Composable
private fun PillButton(text: String, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (accent) CinematicColors.Violet else Color(0x1AFFFFFF))
            .border(1.dp, if (accent) Color.Transparent else Color(0x22FFFFFF), CircleShape)
            .tactileClickable(pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun Chevron(rotated: Boolean = false) {
    val angle by androidx.compose.animation.core.animateFloatAsState(if (rotated) 90f else 0f, tween(200, easing = EaseOutStrong), label = "chev")
    Icon(
        Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = CinematicColors.TextFaint,
        modifier = Modifier.size(20.dp).graphicsRotation(angle)
    )
}

private fun Modifier.graphicsRotation(deg: Float): Modifier =
    this.then(Modifier.rotate(deg))

@Composable
private fun Divider() {
    Box(
        modifier = Modifier
            .padding(start = 60.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0x0FFFFFFF))
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CinematicColors.VioletHi,
    unfocusedBorderColor = Color(0x26FFFFFF),
    focusedLabelColor = CinematicColors.VioletHi,
    unfocusedLabelColor = CinematicColors.TextMuted,
    cursorColor = CinematicColors.VioletHi,
    focusedTextColor = CinematicColors.TextPrimary,
    unfocusedTextColor = CinematicColors.TextPrimary
)

// ───────────────────────────── master editor ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MasterEditorSheet(
    master: MasterConfig,
    globalCfg: AlertSettings,
    initialCreds: MasterCredentials,
    testResult: String?,
    onDismiss: () -> Unit,
    onFetchFingerprint: (MasterConfig, (String) -> Unit) -> Unit,
    onTest: (MasterConfig, MasterCredentials) -> Unit,
    onSave: (MasterConfig, MasterCredentials) -> Unit
) {
    var host by remember(master.id) { mutableStateOf(master.host) }
    var port by remember(master.id) { mutableStateOf(master.apiPort.toString()) }
    var webUrl by remember(master.id) { mutableStateOf(master.webUrl) }
    var username by remember(master.id) { mutableStateOf(initialCreds.username) }
    var password by remember(master.id) { mutableStateOf(initialCreds.password) }
    var fingerprint by remember(master.id) { mutableStateOf(master.sha256Fingerprint) }
    var pendingFingerprint by remember(master.id) { mutableStateOf<String?>(null) }
    fun edited() = master.copy(
        name = host.trim(),
        host = host.trim(),
        apiPort = port.trim().toIntOrNull() ?: 5665,
        webUrl = webUrl.trim(),
        sha256Fingerprint = fingerprint.trim()
    )
    var crit by remember(master.id) { mutableStateOf(master.notifyCriticalDownOverride ?: globalCfg.notifyCriticalDown) }
    var warn by remember(master.id) { mutableStateOf(master.notifyWarningOverride ?: globalCfg.notifyWarning) }

    pendingFingerprint?.let { fp ->
        FingerprintConfirmDialog(
            host = host.trim(),
            fetched = fp,
            current = fingerprint.trim(),
            onDismiss = { pendingFingerprint = null },
            onConfirm = {
                fingerprint = fp
                pendingFingerprint = null
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF12111D),
        contentColor = CinematicColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Dns, CinematicColors.VioletHi)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(master.host, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("${master.versionHint} · :${master.apiPort}", fontSize = 11.5.sp, color = CinematicColors.TextMuted, fontFamily = FontFamily.Monospace)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host, onValueChange = { host = it },
                    label = { Text(stringResource(R.string.settings_field_host)) }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = port, onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.settings_field_port)) }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.width(96.dp)
                )
            }
            OutlinedTextField(
                value = webUrl, onValueChange = { webUrl = it },
                label = { Text(stringResource(R.string.settings_field_web_url)) }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text(stringResource(R.string.settings_field_api_username)) }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text(stringResource(R.string.settings_field_api_password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = fingerprint, onValueChange = { fingerprint = it },
                label = { Text(stringResource(R.string.settings_field_tls_pin)) }, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )

            GlassSurface(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    ToggleRow(Icons.Rounded.ErrorOutline, CinematicColors.Crit, stringResource(R.string.settings_master_critical_down), stringResource(R.string.settings_for_this_master), crit) { crit = it }
                    Divider()
                    ToggleRow(Icons.Rounded.WarningAmber, CinematicColors.Warn, stringResource(R.string.settings_notify_warning_title), stringResource(R.string.settings_for_this_master), warn) { warn = it }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(stringResource(R.string.settings_fetch_cert)) { onFetchFingerprint(edited()) { pendingFingerprint = it } }
                PillButton(stringResource(R.string.settings_test_connection)) {
                    onTest(edited(), MasterCredentials(username, password))
                }
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.Sync, contentDescription = null, tint = CinematicColors.TextFaint, modifier = Modifier.size(16.dp))
            }
            testResult?.let { msg ->
                val good = msg.startsWith("OK") || msg.startsWith("Cert fetched")
                Text(msg, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = if (good) CinematicColors.Mint else if (msg.endsWith("…")) CinematicColors.TextMuted else CinematicColors.Crit)
            }

            Button(
                onClick = {
                    onSave(
                        edited().copy(notifyCriticalDownOverride = crit, notifyWarningOverride = warn),
                        MasterCredentials(username.trim(), password)
                    )
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CinematicColors.Violet)
            ) {
                Text(stringResource(R.string.settings_save), fontWeight = FontWeight.Bold)
            }
        }
    }
}


/** Trust-on-first-use is only safe if the user compares the fingerprint out of band. */
@Composable
private fun FingerprintConfirmDialog(
    host: String,
    fetched: String,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    fun norm(s: String) = s.replace(":", "").uppercase()
    val changed = current.isNotBlank() && norm(current) != norm(fetched)
    val same = current.isNotBlank() && !changed
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141222),
        title = {
            Text(
                if (changed) stringResource(R.string.settings_cert_changed_title) else stringResource(R.string.settings_cert_confirm_title),
                color = if (changed) CinematicColors.Crit else CinematicColors.TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.settings_cert_sent_by, host),
                    color = CinematicColors.TextMuted, fontSize = 12.5.sp
                )
                Text(fetched, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = CinematicColors.TextPrimary)
                if (changed) Text(
                    stringResource(R.string.settings_cert_differs_warning),
                    color = CinematicColors.Crit, fontSize = 12.sp
                )
                if (same) Text(stringResource(R.string.settings_cert_matches_stored), color = CinematicColors.Mint, fontSize = 12.sp)
                Text(
                    stringResource(R.string.settings_cert_compare_hint, host),
                    fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = CinematicColors.TextMuted
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.settings_cert_matches_pin), color = if (changed) CinematicColors.Crit else CinematicColors.VioletHi, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel), color = CinematicColors.TextMuted) }
        }
    )
}

@Composable
private fun BackupPasswordDialog(
    title: String,
    message: String,
    confirm: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val mismatch = confirm && pw.isNotEmpty() && pw != pw2
    val tooShort = pw.isNotEmpty() && pw.length < 8
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141222),
        title = { Text(title, color = CinematicColors.TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message, color = CinematicColors.TextMuted, fontSize = 12.5.sp)
                OutlinedTextField(
                    value = pw, onValueChange = { pw = it }, singleLine = true,
                    label = { Text(stringResource(R.string.settings_password)) }, visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
                )
                if (confirm) OutlinedTextField(
                    value = pw2, onValueChange = { pw2 = it }, singleLine = true,
                    label = { Text(stringResource(R.string.settings_password_confirm)) }, visualTransformation = PasswordVisualTransformation(),
                    isError = mismatch,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
                )
                when {
                    tooShort -> Text(stringResource(R.string.settings_password_too_short), color = CinematicColors.Crit, fontSize = 11.sp)
                    mismatch -> Text(stringResource(R.string.settings_password_mismatch), color = CinematicColors.Crit, fontSize = 11.sp)
                    confirm && pw.isEmpty() -> Text(stringResource(R.string.settings_password_empty_hint), color = CinematicColors.Warn, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = !mismatch && !tooShort && (confirm || pw.isNotEmpty()),
                onClick = { onConfirm(pw) }
            ) { Text(if (confirm) stringResource(R.string.settings_export) else stringResource(R.string.settings_import), color = CinematicColors.VioletHi, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel), color = CinematicColors.TextMuted) }
        }
    )
}
