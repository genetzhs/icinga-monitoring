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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
            title = "Κρυπτογράφηση backup",
            message = "Οι κωδικοί API κρυπτογραφούνται (AES-256) με αυτόν τον κωδικό. Χωρίς κωδικό, το αρχείο δεν περιέχει credentials.",
            confirm = true,
            onDismiss = { showExportDialog = false },
            onConfirm = { pw ->
                exportPassword = pw
                showExportDialog = false
                exportLauncher.launch("nagstamon-backup.json")
            }
        )
    }
    pendingImport?.let { raw ->
        BackupPasswordDialog(
            title = "Κωδικός backup",
            message = "Το αρχείο έχει κρυπτογραφημένα credentials.",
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
                Text("CONFIGURATION", color = CinematicColors.VioletHi, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Ρυθμίσεις", color = CinematicColors.TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
                Text(
                    text = summaryLine(cfg),
                    color = CinematicColors.TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        // ── Masters ─────────────────────────────────────────────
        item {
            Group("Icinga2 Masters") {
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
                        creds.username.isBlank() -> "Λείπουν credentials — πάτα για ρύθμιση"
                        st == null -> "${creds.username} · αναμονή poll"
                        ok -> "${creds.username} · ${st.latencyMs} ms · TLS pinned"
                        else -> st.error ?: "Μη διαθέσιμος"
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
            Group("Ειδοποιήσεις") {
                ToggleRow(Icons.Rounded.ErrorOutline, CinematicColors.Crit, "Critical & Host Down", "Υψηλή προτεραιότητα, πάντα με ήχο", cfg.notifyCriticalDown) {
                    onUpdateSettings(cfg.copy(notifyCriticalDown = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.WarningAmber, CinematicColors.Warn, "Warnings", "Ειδοποίηση για HARD WARNING", cfg.notifyWarning) {
                    onUpdateSettings(cfg.copy(notifyWarning = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.HelpOutline, CinematicColors.Unkn, "Unknown", "Ειδοποίηση για HARD UNKNOWN", cfg.notifyUnknown) {
                    onUpdateSettings(cfg.copy(notifyUnknown = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.Bedtime, CinematicColors.Sky, "Ώρες ησυχίας", "23:00–07:00 σίγαση Warning/Unknown · τα Critical περνούν", cfg.quietHoursEnabled) {
                    onUpdateSettings(cfg.copy(quietHoursEnabled = it))
                }
                Divider()
                SettingRow(Icons.Rounded.MusicNote, CinematicColors.Magenta, "Ήχος & δόνηση Critical", "Άνοιγμα ρυθμίσεων καναλιού Android", onClick = {
                    context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        putExtra(Settings.EXTRA_CHANNEL_ID, AlertNotifier.CH_CRITICAL)
                    })
                }) { Chevron() }
                Divider()
                SettingRow(Icons.Rounded.NotificationsActive, CinematicColors.VioletHi, "Δοκιμαστική ειδοποίηση", "Στέλνει ένα δείγμα CRITICAL τώρα", onClick = onTestNotification) {
                    PillButton("Αποστολή", onClick = onTestNotification)
                }
            }
        }

        // ── Noise control ───────────────────────────────────────
        item {
            Group("Έλεγχος θορύβου") {
                ChoiceRow(Icons.Rounded.HourglassBottom, CinematicColors.Warn, "Ελάχ. διάρκεια HARD", "Αγνόησε σύντομα blips (π.χ. ping4)",
                    options = listOf(0 to "0'", 5 to "5'", 10 to "10'", 15 to "15'"), selected = cfg.minDurationMinutes) {
                    onUpdateSettings(cfg.copy(minDurationMinutes = it))
                }
                Divider()
                ChoiceRow(Icons.Rounded.Layers, CinematicColors.Sky, "Επιβεβαίωση", "Διαδοχικά polls πριν την ειδοποίηση",
                    options = listOf(1 to "1 poll", 2 to "2 polls", 3 to "3 polls"), selected = cfg.confirmationPolls) {
                    onUpdateSettings(cfg.copy(confirmationPolls = it))
                }
                Divider()
                ChoiceRow(Icons.Rounded.Repeat, CinematicColors.Magenta, "Υπενθύμιση", "Μία επανάληψη αν μείνει CRITICAL χωρίς χειρισμό",
                    options = listOf(0 to "Off", 30 to "30'", 60 to "1h"), selected = cfg.escalationMinutes) {
                    onUpdateSettings(cfg.copy(escalationMinutes = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.Waves, CinematicColors.Unkn, "Αγνόηση flapping", "Καμία ειδοποίηση όσο το Icinga βλέπει flapping", cfg.ignoreFlapping) {
                    onUpdateSettings(cfg.copy(ignoreFlapping = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.ShowChart, CinematicColors.TextMuted, "Και SOFT states", "Ειδοποίηση πριν το max_check_attempts", cfg.includeSoftStates) {
                    onUpdateSettings(cfg.copy(includeSoftStates = it))
                }
                Divider()
                ToggleRow(Icons.Rounded.VerifiedUser, CinematicColors.Mint, "Αγνόηση Ack & Downtime", "Χωρίς ειδοποιήσεις για όσα έχουν χειριστεί", cfg.ignoreAckAndDowntime) {
                    onUpdateSettings(cfg.copy(ignoreAckAndDowntime = it))
                }
                Divider()
                SettingRow(Icons.Rounded.FilterAlt, CinematicColors.VioletHi, "Εξαιρέσεις services",
                    cfg.exclusionRegex.ifBlank { "Καμία" }, subtitleMono = true, onClick = { regexOpen = !regexOpen }) {
                    Chevron(rotated = regexOpen)
                }
                AnimatedVisibility(regexOpen, enter = expandVertically(tween(220, easing = EaseOutStrong)) + fadeIn(), exit = shrinkVertically(tween(160)) + fadeOut()) {
                    var draft by remember(cfg.exclusionRegex) { mutableStateOf(cfg.exclusionRegex) }
                    val valid = draft.isBlank() || runCatching { Regex(draft) }.isSuccess
                    InlineEditor(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = "smart|throttl|procs",
                        error = if (!valid) "Μη έγκυρο regex" else null,
                        canSave = valid && draft != cfg.exclusionRegex,
                        onSave = { onUpdateSettings(cfg.copy(exclusionRegex = draft.trim())); regexOpen = false }
                    )
                }
            }
        }

        // ── Polling ─────────────────────────────────────────────
        item {
            Group("Polling") {
                val selected = if (!cfg.useForegroundService) 15 else cfg.pollIntervalMinutes
                ChoiceRow(Icons.Rounded.Timer, CinematicColors.Mint, "Συχνότητα ελέγχου",
                    if (cfg.useForegroundService) "Foreground service · σταθερά στο παρασκήνιο" else "Εξοικονόμηση μπαταρίας (WorkManager)",
                    options = listOf(1 to "1'", 2 to "2'", 5 to "5'", 15 to "15' eco"), selected = selected) { mins ->
                    onUpdateSettings(
                        if (mins == 15) cfg.copy(useForegroundService = false, pollIntervalMinutes = 15)
                        else cfg.copy(useForegroundService = true, pollIntervalMinutes = mins)
                    )
                }
            }
        }

        // ── Language ────────────────────────────────────────────
        item {
            Group("Γλώσσα / Language") {
                val langs = listOf("", "en", "el")
                ChoiceRow(Icons.Rounded.Language, CinematicColors.Sky, "Γλώσσα εφαρμογής / App language", "",
                    options = listOf(0 to "System", 1 to "English", 2 to "Ελληνικά"),
                    selected = langs.indexOf(cfg.language).coerceAtLeast(0)) { idx ->
                    onUpdateSettings(cfg.copy(language = langs[idx]))
                }
            }
        }

        // ── Security & backup ───────────────────────────────────
        item {
            Group("Ασφάλεια & Backup") {
                ToggleRow(Icons.Rounded.Fingerprint, CinematicColors.VioletHi, "Κλείδωμα εφαρμογής", "Δακτυλικό ή PIN συσκευής στο άνοιγμα", cfg.biometricLockEnabled) {
                    onUpdateSettings(cfg.copy(biometricLockEnabled = it))
                }
                Divider()
                SettingRow(Icons.Rounded.Send, CinematicColors.Sky, "Push relay (ntfy / webhook)",
                    cfg.pushRelayUrl.ifBlank { "Απενεργοποιημένο" }, subtitleMono = cfg.pushRelayUrl.isNotBlank(),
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
                SettingRow(Icons.Rounded.Backup, CinematicColors.Mint, "Backup ρυθμίσεων", "JSON · credentials μόνο κρυπτογραφημένα") {
                    PillButton("Export") { showExportDialog = true }
                    Spacer(Modifier.width(6.dp))
                    PillButton("Import") { importLauncher.launch(arrayOf("application/json", "*/*")) }
                }
            }
        }

        item {
            Text(
                text = "Nagstamon Mobile · Icinga2 API :5665 · ${state.masters.size} masters",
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

private fun summaryLine(cfg: AlertSettings): String {
    val sev = buildList {
        if (cfg.notifyCriticalDown) add("Critical")
        if (cfg.notifyWarning) add("Warning")
        if (cfg.notifyUnknown) add("Unknown")
    }.ifEmpty { listOf("καμία") }.joinToString("/")
    val poll = if (cfg.useForegroundService) "${cfg.pollIntervalMinutes}'" else "15' eco"
    return "Ειδοποιήσεις: $sev · poll $poll · min ${cfg.minDurationMinutes}'"
}

// ───────────────────────────── building blocks ─────────────────────────────

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title.uppercase(),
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
            Text(error ?: if (canSave) "Μη αποθηκευμένες αλλαγές" else "Ενεργό",
                color = if (error != null) CinematicColors.Crit else CinematicColors.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            if (canSave) PillButton("Αποθήκευση", accent = true, onClick = onSave)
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
                    label = { Text("Host") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = port, onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    label = { Text("Port") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.width(96.dp)
                )
            }
            OutlinedTextField(
                value = webUrl, onValueChange = { webUrl = it },
                label = { Text("IcingaWeb2 URL") }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text("API username") }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text("API password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = fingerprint, onValueChange = { fingerprint = it },
                label = { Text("TLS SHA-256 pin") }, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )

            GlassSurface(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    ToggleRow(Icons.Rounded.ErrorOutline, CinematicColors.Crit, "Critical & Down", "Για αυτόν τον master", crit) { crit = it }
                    Divider()
                    ToggleRow(Icons.Rounded.WarningAmber, CinematicColors.Warn, "Warnings", "Για αυτόν τον master", warn) { warn = it }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Λήψη cert") { onFetchFingerprint(edited()) { pendingFingerprint = it } }
                PillButton("Test σύνδεσης") {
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
                Text("Αποθήκευση", fontWeight = FontWeight.Bold)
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
                if (changed) "Το certificate άλλαξε!" else "Επιβεβαίωση certificate",
                color = if (changed) CinematicColors.Crit else CinematicColors.TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "SHA-256 του certificate που έστειλε το $host:",
                    color = CinematicColors.TextMuted, fontSize = 12.5.sp
                )
                Text(fetched, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = CinematicColors.TextPrimary)
                if (changed) Text(
                    "Διαφέρει από το pin που είναι αποθηκευμένο. Αν δεν άλλαξες εσύ το certificate, μπορεί κάποιος να παρεμβάλλεται στη σύνδεση.",
                    color = CinematicColors.Crit, fontSize = 12.sp
                )
                if (same) Text("Ίδιο με το αποθηκευμένο pin.", color = CinematicColors.Mint, fontSize = 12.sp)
                Text(
                    "Σύγκρινέ το στον master με:\nopenssl x509 -noout -fingerprint -sha256 -in /var/lib/icinga2/certs/$host.crt",
                    fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = CinematicColors.TextMuted
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onConfirm) {
                Text("Ταιριάζει — pin", color = if (changed) CinematicColors.Crit else CinematicColors.VioletHi, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Άκυρο", color = CinematicColors.TextMuted) }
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
                    label = { Text("Κωδικός") }, visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
                )
                if (confirm) OutlinedTextField(
                    value = pw2, onValueChange = { pw2 = it }, singleLine = true,
                    label = { Text("Επιβεβαίωση") }, visualTransformation = PasswordVisualTransformation(),
                    isError = mismatch,
                    shape = RoundedCornerShape(12.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()
                )
                when {
                    tooShort -> Text("Τουλάχιστον 8 χαρακτήρες", color = CinematicColors.Crit, fontSize = 11.sp)
                    mismatch -> Text("Οι κωδικοί δεν ταιριάζουν", color = CinematicColors.Crit, fontSize = 11.sp)
                    confirm && pw.isEmpty() -> Text("Κενό = export χωρίς credentials", color = CinematicColors.Warn, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = !mismatch && !tooShort && (confirm || pw.isNotEmpty()),
                onClick = { onConfirm(pw) }
            ) { Text(if (confirm) "Export" else "Import", color = CinematicColors.VioletHi, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Άκυρο", color = CinematicColors.TextMuted) }
        }
    )
}
