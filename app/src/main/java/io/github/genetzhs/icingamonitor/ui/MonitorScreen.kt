package io.github.genetzhs.icingamonitor.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterStatus
import io.github.genetzhs.icingamonitor.domain.Severity
import io.github.genetzhs.icingamonitor.ui.theme.CinematicColors
import io.github.genetzhs.icingamonitor.ui.theme.GlassSurface
import io.github.genetzhs.icingamonitor.ui.theme.TelemetryRing
import io.github.genetzhs.icingamonitor.ui.theme.tactileClickable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    state: MonitorUiState,
    countdownSeconds: Int,
    onRefresh: () -> Unit,
    onToggleMaster: (String) -> Unit,
    onToggleSeverity: (Severity) -> Unit,
    onSearchChange: (String) -> Unit,
    onCycleAckFilter: () -> Unit,
    onToggleHardOnly: () -> Unit,
    onToggleHideMuted: () -> Unit,
    onToggleGroupByHost: () -> Unit,
    onResetFilters: () -> Unit,
    onMuteProblem: (String, Int) -> Unit,
    onUnmuteProblem: (String) -> Unit,
    onAckProblem: (IcingaProblem, io.github.genetzhs.icingamonitor.domain.AckOptions) -> Unit,
    onDowntimeProblem: (IcingaProblem, io.github.genetzhs.icingamonitor.domain.DowntimeOptions) -> Unit,
    onRecheckProblem: (IcingaProblem) -> Unit,
    onGoToSettings: () -> Unit,
    requestedProblem: IcingaProblem? = null,
    onRequestedProblemShown: () -> Unit = {}
) {
    var selectedProblem by remember { mutableStateOf<IcingaProblem?>(null) }
    val expandedHosts = remember { mutableStateMapOf<String, Boolean>() }
    var ackTarget by remember { mutableStateOf<IcingaProblem?>(null) }
    var downtimeTarget by remember { mutableStateOf<IcingaProblem?>(null) }
    ackTarget?.let { t ->
        AckDialog(t, onDismiss = { ackTarget = null }) { opts -> onAckProblem(t, opts); ackTarget = null }
    }
    downtimeTarget?.let { t ->
        DowntimeDialog(t, onDismiss = { downtimeTarget = null }) { opts -> onDowntimeProblem(t, opts); downtimeTarget = null }
    }
    LaunchedEffect(requestedProblem) {
        if (requestedProblem != null) {
            selectedProblem = requestedProblem
            onRequestedProblemShown()
        }
    }
    val context = LocalContext.current
    val totalCountdownSec = state.alertSettings.pollIntervalMinutes.coerceIn(1, 15) * 60

    val pullState = rememberPullToRefreshState()
    if (pullState.isRefreshing) {
        LaunchedEffect(true) {
            onRefresh()
        }
    }
    LaunchedEffect(state.isPolling) {
        if (!state.isPolling && pullState.isRefreshing) {
            pullState.endRefresh()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(pullState.nestedScrollConnection)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            item {
                HeaderBar(
                    lastPollEpochSec = state.lastPollEpochSec,
                    isPolling = state.isPolling,
                    masterCount = state.masters.size,
                    countdownSeconds = countdownSeconds,
                    totalCountdownSec = totalCountdownSec,
                    onRefresh = onRefresh
                )
            }

        // Credentials missing banner
        if (state.anyCredentialsMissing) {
            item {
                GlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onGoToSettings() },
                    borderColor = Color(0x70FFB547),
                    highlightBrush = Brush.linearGradient(
                        listOf(Color(0x28FFB547), Color(0x0DFFB547))
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = CinematicColors.Warn
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.monitor_credentials_required_title),
                                color = CinematicColors.TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.monitor_credentials_required_body),
                                color = CinematicColors.TextMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        }

        // Hero Ring Card
        item {
            HeroStatusCard(state = state)
        }

        // Full-Width Master Rows
        itemsIndexed(state.masters, key = { _, m -> m.id }) { _, master ->
            val count = state.countByMaster[master.id] ?: 0
            val status = state.masterStatuses[master.id]
            val selected = state.filter.selectedMasterId == master.id
            val totalForRatio = maxOf(state.countByMaster.values.sum(), 1)
            val worstColors = worstMasterGradient(
                problems = state.filteredProblems.filter {
                    it.masterId == master.id && (it.severity == Severity.CRITICAL || it.severity == Severity.DOWN)
                },
                count = count,
                status = status
            )
            MasterRowCard(
                master = master,
                status = status,
                count = count,
                progress = if (count == 0) 1f else (count.toFloat() / totalForRatio).coerceAtLeast(0.18f),
                ringColors = worstColors,
                selected = selected,
                onClick = { onToggleMaster(master.id) }
            )
        }

        // 4 Gradient Severity Rings
        item {
            SeverityRingsGrid(
                down = state.countDown,
                crit = state.countCrit,
                warn = state.countWarn,
                unkn = state.countUnkn,
                total = state.totalActiveCount,
                selected = state.filter.selectedSeverity,
                onSelect = onToggleSeverity
            )
        }

        // Search + Pills
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                    cornerRadius = 14.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = CinematicColors.TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        BasicTextField(
                            value = state.filter.searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = CinematicColors.TextPrimary,
                                fontSize = 13.sp
                            ),
                            cursorBrush = SolidColor(CinematicColors.VioletHi),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (state.filter.searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.monitor_search_placeholder),
                                        color = CinematicColors.TextFaint,
                                        fontSize = 13.sp
                                    )
                                }
                                inner()
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterPill(
                        text = when (state.filter.ackFilter) {
                            AckFilterMode.UNHANDLED -> stringResource(R.string.monitor_filter_show_unhandled)
                            AckFilterMode.ACK_DT_ONLY -> stringResource(R.string.monitor_filter_show_ack_dt_only, state.ackDtCount)
                            AckFilterMode.ALL -> stringResource(R.string.monitor_filter_show_all)
                        },
                        active = state.filter.ackFilter != AckFilterMode.UNHANDLED,
                        onClick = onCycleAckFilter
                    )
                    FilterPill(stringResource(R.string.monitor_filter_hard_only), state.filter.hardOnly, onToggleHardOnly)
                    FilterPill(stringResource(R.string.monitor_filter_hide_muted, state.mutedKeys.size), state.filter.hideMuted, onToggleHideMuted)
                    FilterPill(stringResource(R.string.monitor_filter_group_by_host), state.filter.groupByHost, onToggleGroupByHost)
                    FilterPill(stringResource(R.string.monitor_filter_reset), false, onResetFilters)
                }
            }
        }

        // Problem Cards or Empty State
        if (state.filteredProblems.isEmpty()) {
            item {
                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 34.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0x2645E3A5)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = CinematicColors.Mint
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        val filtersActive = state.filter.ackFilter != AckFilterMode.UNHANDLED ||
                            state.filter.selectedSeverity != null ||
                            state.filter.selectedMasterId != null ||
                            state.filter.searchQuery.isNotBlank()
                        Text(
                            text = if (filtersActive) stringResource(R.string.monitor_empty_no_results) else pluralStringResource(R.plurals.monitor_empty_all_clear, state.masters.size, state.masters.size),
                            color = CinematicColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (filtersActive) activeFiltersSummary(state.filter) else stringResource(R.string.monitor_empty_no_unhandled),
                            color = CinematicColors.TextMuted,
                            fontSize = 12.5.sp
                        )
                        if (filtersActive) {
                            Spacer(modifier = Modifier.height(12.dp))
                            FilterPill(stringResource(R.string.monitor_filter_clear), true, onResetFilters)
                        }
                    }
                }
            }
        } else if (state.filter.groupByHost) {
            // Problems are sorted worst-first, so each group's first entry is its worst one.
            val groups = state.filteredProblems.groupBy { it.masterId + "|" + it.hostName }
            groups.forEach { (groupKey, list) ->
                if (list.size == 1) {
                    val problem = list.first()
                    item(key = problem.key) {
                        ProblemCard(
                            problem = problem,
                            isMuted = problem.key in state.mutedKeys,
                            onQuickMute = {
                                if (problem.key in state.mutedKeys) onUnmuteProblem(problem.key)
                                else onMuteProblem(problem.key, 4)
                            },
                            onClick = { selectedProblem = problem }
                        )
                    }
                } else {
                    val expanded = expandedHosts[groupKey] == true
                    item(key = "host:$groupKey") {
                        HostGroupHeader(
                            hostName = list.first().hostName,
                            masterHost = list.first().masterHost,
                            problems = list,
                            expanded = expanded,
                            onToggle = { expandedHosts[groupKey] = !expanded }
                        )
                    }
                    if (expanded) {
                        list.forEach { problem ->
                            item(key = problem.key) {
                                Box(Modifier.padding(start = 14.dp)) {
                                    ProblemCard(
                                        problem = problem,
                                        isMuted = problem.key in state.mutedKeys,
                                        onQuickMute = {
                                            if (problem.key in state.mutedKeys) onUnmuteProblem(problem.key)
                                            else onMuteProblem(problem.key, 4)
                                        },
                                        onClick = { selectedProblem = problem }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            itemsIndexed(state.filteredProblems, key = { _, p -> p.key }) { _, problem ->
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 6 }
                ) {
                    ProblemCard(
                        problem = problem,
                        isMuted = problem.key in state.mutedKeys,
                        onQuickMute = {
                            if (problem.key in state.mutedKeys) onUnmuteProblem(problem.key)
                            else onMuteProblem(problem.key, 4)
                        },
                        onClick = { selectedProblem = problem }
                    )
                }
            }
        }
        }

        PullToRefreshContainer(
            state = pullState,
            modifier = Modifier.align(Alignment.TopCenter),
            containerColor = Color(0xFF1A1829),
            contentColor = CinematicColors.VioletHi
        )
    }

    // Detail ModalBottomSheet
    selectedProblem?.let { p ->
        ModalBottomSheet(
            onDismissRequest = { selectedProblem = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF141222),
            contentColor = CinematicColors.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SeverityBadge(p.severity, p.stateLabel)
                    MetaTag(p.attemptLabel)
                    if (p.isAcknowledged) MetaTag(stringResource(R.string.monitor_tag_ack), highlighted = true)
                    if (p.inDowntime) MetaTag(stringResource(R.string.monitor_tag_downtime), highlighted = true)
                }

                Text(
                    text = p.hostName,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = CinematicColors.TextPrimary
                )
                Text(
                    text = p.serviceName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFD2CDE4)
                )

                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp
                ) {
                    Text(
                        text = p.output,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        color = CinematicColors.TextPrimary,
                        modifier = Modifier.padding(13.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KvBox(stringResource(R.string.monitor_detail_master), p.masterHost, Modifier.weight(1f))
                    KvBox(stringResource(R.string.monitor_detail_duration), formatDuration(p.lastStateChangeEpochSec), Modifier.weight(1f))
                }

                // Icinga2 API Actions (ACK / DT 1h / Recheck)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            ackTarget = p
                            selectedProblem = null
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x2E4FC3F7))
                    ) {
                        Text(stringResource(R.string.monitor_action_ack), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = CinematicColors.Sky)
                    }
                    Button(
                        onClick = {
                            downtimeTarget = p
                            selectedProblem = null
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x2EFFB547))
                    ) {
                        Text(stringResource(R.string.monitor_action_downtime), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = CinematicColors.Warn)
                    }
                    Button(
                        onClick = {
                            onRecheckProblem(p)
                            selectedProblem = null
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x2E45E3A5))
                    ) {
                        Text(stringResource(R.string.monitor_action_recheck), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = CinematicColors.Mint)
                    }
                }

                // Local Mute / Snooze controls
                val isMuted = p.key in state.mutedKeys
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isMuted) {
                        Button(
                            onClick = {
                                onUnmuteProblem(p.key)
                                selectedProblem = null
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0x3345E3A5))
                        ) {
                            Text(stringResource(R.string.monitor_action_unmute), fontSize = 12.sp, color = CinematicColors.Mint)
                        }
                    } else {
                        listOf(
                            1 to stringResource(R.string.monitor_action_mute_1h),
                            4 to stringResource(R.string.monitor_action_mute_4h),
                            24 to stringResource(R.string.monitor_action_mute_24h)
                        ).forEach { (hrs, lbl) ->
                            Button(
                                onClick = {
                                    onMuteProblem(p.key, hrs)
                                    selectedProblem = null
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0x18FFFFFF))
                            ) {
                                Text(lbl, fontSize = 11.5.sp, color = CinematicColors.TextPrimary)
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val url = "${p.masterWebUrl.trimEnd('/')}/monitoring/host/show?host=${Uri.encode(p.hostName)}"
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CinematicColors.Violet)
                ) {
                    Text(stringResource(R.string.monitor_action_open_icingaweb2), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun HeaderBar(
    lastPollEpochSec: Long,
    isPolling: Boolean,
    masterCount: Int,
    countdownSeconds: Int,
    totalCountdownSec: Int,
    onRefresh: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "refresh")
    val spin by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )

    val countdownProgress = if (isPolling) 1f else (countdownSeconds.toFloat() / totalCountdownSec.coerceAtLeast(1)).coerceIn(0f, 1f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(CinematicColors.Mint)
                )
                Text(
                    text = stringResource(R.string.monitor_header_live_telemetry),
                    color = CinematicColors.VioletHi,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
            }
            Text(
                text = stringResource(R.string.app_name),
                color = CinematicColors.TextPrimary,
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.8).sp
            )
            Text(
                text = if (isPolling) pluralStringResource(R.plurals.monitor_header_polling, masterCount, masterCount) else if (lastPollEpochSec > 0) stringResource(R.string.monitor_header_synced_at, formatEpoch(lastPollEpochSec)) else stringResource(R.string.monitor_header_ready),
                color = CinematicColors.TextMuted,
                fontSize = 12.sp
            )
        }

        // Cinematic 120s Countdown Ring + Tap to Manual Refresh
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(enabled = !isPolling) { onRefresh() },
            contentAlignment = Alignment.Center
        ) {
            TelemetryRing(
                progress = countdownProgress,
                gradientColors = if (isPolling) {
                    listOf(CinematicColors.Mint, CinematicColors.Sky)
                } else {
                    listOf(CinematicColors.VioletHi, CinematicColors.Magenta)
                },
                strokeWidth = 3.5.dp,
                modifier = Modifier.size(46.dp)
            ) {
                if (isPolling) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.monitor_cd_polling),
                        tint = CinematicColors.Mint,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(spin)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.monitor_countdown_seconds, countdownSeconds),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = CinematicColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroStatusCard(state: MonitorUiState) {
    val critHard = state.heroCriticalHardCount
    val total = state.totalActiveCount
    val ratio = if (critHard == 0) 1f else (critHard.toFloat() / total.coerceAtLeast(critHard).coerceAtLeast(1)).coerceIn(0.25f, 1f)
    val animatedBar by animateFloatAsState(targetValue = ratio, animationSpec = tween(500), label = "bar")

    val ringColors = if (critHard == 0) {
        listOf(CinematicColors.Mint, CinematicColors.Sky)
    } else {
        listOf(CinematicColors.Violet, CinematicColors.Magenta, CinematicColors.Crit)
    }

    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TelemetryRing(
                progress = ratio,
                gradientColors = ringColors,
                strokeWidth = 6.5.dp,
                modifier = Modifier.size(80.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$critHard",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (critHard == 0) CinematicColors.Mint else CinematicColors.TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.monitor_hero_critical_label),
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = CinematicColors.TextMuted
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pluralStringResource(R.plurals.monitor_hero_critical_alerts, critHard, critHard),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = CinematicColors.TextPrimary
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (critHard == 0 && total == 0) {
                        stringResource(R.string.monitor_hero_all_healthy)
                    } else {
                        stringResource(R.string.monitor_hero_warn_unkn_summary, state.countWarn, state.countUnkn)
                    },
                    fontSize = 12.sp,
                    color = CinematicColors.TextMuted
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(Color(0x14FFFFFF))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedBar)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(ringColors))
                    )
                }
            }
        }
    }
}

@Composable
private fun MasterRowCard(
    master: MasterConfig,
    status: MasterStatus?,
    count: Int,
    progress: Float,
    ringColors: List<Color>,
    selected: Boolean,
    onClick: () -> Unit
) {
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.98f) { onClick() },
        cornerRadius = 18.dp,
        highlighted = selected,
        highlightBrush = if (selected) {
            Brush.linearGradient(listOf(Color(0x458B5CF6), Color(0x1AE85DCB)))
        } else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = master.host,
                    color = CinematicColors.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val unreachableText = stringResource(R.string.monitor_master_unreachable)
                val subText = when {
                    status == null -> "${master.versionHint} · :${master.apiPort}"
                    status.isReachable -> stringResource(R.string.monitor_master_latency, master.versionHint, status.latencyMs)
                    else -> stringResource(R.string.monitor_master_error, status.error ?: unreachableText)
                }
                Text(
                    text = subText,
                    color = if (status?.isReachable == false) CinematicColors.Crit else CinematicColors.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TelemetryRing(
                progress = progress,
                gradientColors = ringColors,
                strokeWidth = 3.8.dp,
                modifier = Modifier.size(38.dp)
            ) {
                Text(
                    text = "$count",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = CinematicColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun SeverityRingsGrid(
    down: Int,
    crit: Int,
    warn: Int,
    unkn: Int,
    total: Int,
    selected: Severity?,
    onSelect: (Severity) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SevTile("DOWN", down, total, listOf(CinematicColors.Down, Color(0xFFFF758F)), CinematicColors.Down, selected == Severity.DOWN, Modifier.weight(1f)) { onSelect(Severity.DOWN) }
        SevTile("CRIT", crit, total, listOf(CinematicColors.Crit, CinematicColors.Magenta), CinematicColors.Crit, selected == Severity.CRITICAL, Modifier.weight(1f)) { onSelect(Severity.CRITICAL) }
        SevTile("WARN", warn, total, listOf(CinematicColors.Warn, Color(0xFFFF7B54)), CinematicColors.Warn, selected == Severity.WARNING, Modifier.weight(1f)) { onSelect(Severity.WARNING) }
        SevTile("UNKN", unkn, total, listOf(CinematicColors.Violet, CinematicColors.Sky), CinematicColors.Unkn, selected == Severity.UNKNOWN, Modifier.weight(1f)) { onSelect(Severity.UNKNOWN) }
    }
}

@Composable
private fun SevTile(
    label: String,
    count: Int,
    total: Int,
    grad: List<Color>,
    textColor: Color,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val ratio = if (total == 0 || count == 0) 0f else (count.toFloat() / total).coerceAtLeast(0.16f)
    GlassSurface(
        modifier = modifier.tactileClickable(pressedScale = 0.96f) { onClick() },
        cornerRadius = 18.dp,
        borderColor = if (selected) textColor.copy(alpha = 0.65f) else CinematicColors.Edge,
        highlightBrush = if (selected) Brush.verticalGradient(listOf(textColor.copy(alpha = 0.22f), textColor.copy(alpha = 0.08f))) else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TelemetryRing(
                progress = ratio,
                gradientColors = grad,
                strokeWidth = 4.5.dp,
                modifier = Modifier.size(46.dp)
            ) {
                Text(
                    text = "$count",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = textColor
                )
            }
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = CinematicColors.TextMuted
            )
        }
    }
}

@Composable
private fun FilterPill(text: String, active: Boolean, onClick: () -> Unit) {
    GlassSurface(
        modifier = Modifier.tactileClickable(pressedScale = 0.96f) { onClick() },
        cornerRadius = 999.dp,
        borderColor = if (active) Color(0x73B79CFF) else CinematicColors.Edge,
        highlightBrush = if (active) Brush.horizontalGradient(listOf(Color(0x388B5CF6), Color(0x22E85DCB))) else null
    ) {
        Text(
            text = text,
            color = if (active) Color.White else CinematicColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun ProblemCard(
    problem: IcingaProblem,
    isMuted: Boolean,
    onQuickMute: () -> Unit,
    onClick: () -> Unit
) {
    val barColor = severityColor(problem.severity)
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.98f) { onClick() },
        cornerRadius = 20.dp
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(3.5.dp)
                    .height(68.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(barColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SeverityBadge(problem.severity, problem.stateLabel)
                        MetaTag(problem.attemptLabel)
                        if (problem.isAcknowledged) MetaTag(stringResource(R.string.monitor_tag_ack), highlighted = true)
                        if (problem.inDowntime) MetaTag(stringResource(R.string.monitor_tag_dt), highlighted = true)
                        if (isMuted) MetaTag(stringResource(R.string.monitor_tag_muted), highlighted = true)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatDuration(problem.lastStateChangeEpochSec),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CinematicColors.TextMuted
                        )
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (isMuted) Color(0x30B79CFF) else Color(0x10FFFFFF))
                                .clickable { onQuickMute() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = stringResource(R.string.monitor_cd_quick_mute_4h),
                                tint = if (isMuted) CinematicColors.VioletHi else CinematicColors.TextFaint,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = problem.hostName,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = CinematicColors.TextPrimary
                )
                Text(
                    text = problem.serviceName,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFD2CDE4)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = problem.output,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = CinematicColors.TextMuted
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = problem.masterHost,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = CinematicColors.TextFaint
                )
            }
        }
    }
}

@Composable
private fun HostGroupHeader(
    hostName: String,
    masterHost: String,
    problems: List<IcingaProblem>,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val worst = problems.first()
    val c = severityColor(worst.severity)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x0FFFFFFF))
            .tactileClickable(pressedScale = 0.985f) { onToggle() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hostName, color = CinematicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.monitor_host_group_count, problems.size, problems.size) + " · " + masterHost.substringBefore('.'),
                color = CinematicColors.TextMuted, fontSize = 11.5.sp
            )
        }
        SeverityBadge(worst.severity, worst.stateLabel)
        Spacer(Modifier.width(8.dp))
        Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null, tint = CinematicColors.TextMuted
        )
    }
}

@Composable
private fun SeverityBadge(severity: Severity, label: String = severity.label) {
    val c = severityColor(severity)
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(c.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = c,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
private fun MetaTag(text: String, highlighted: Boolean = false) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (highlighted) Color(0x284FC3F7) else Color(0x10FFFFFF))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = if (highlighted) CinematicColors.Sky else CinematicColors.TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun KvBox(key: String, value: String, modifier: Modifier = Modifier) {
    GlassSurface(modifier = modifier, cornerRadius = 14.dp) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = key.uppercase(),
                fontSize = 9.5.sp,
                color = CinematicColors.TextMuted,
                letterSpacing = 0.8.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = CinematicColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun severityColor(sev: Severity): Color = when (sev) {
    Severity.DOWN -> CinematicColors.Down
    Severity.CRITICAL -> CinematicColors.Crit
    Severity.WARNING -> CinematicColors.Warn
    Severity.UNKNOWN -> CinematicColors.Unkn
}

private fun worstMasterGradient(
    problems: List<IcingaProblem>,
    count: Int,
    status: MasterStatus?
): List<Color> {
    if (status?.isReachable == false) return listOf(CinematicColors.Down, CinematicColors.Crit)
    if (count == 0 || problems.isEmpty()) return listOf(CinematicColors.Mint, CinematicColors.Sky)
    return when {
        problems.any { it.severity == Severity.DOWN } -> listOf(CinematicColors.Down, Color(0xFFFF758F))
        problems.any { it.severity == Severity.CRITICAL } -> listOf(CinematicColors.Crit, CinematicColors.Magenta)
        problems.any { it.severity == Severity.WARNING } -> listOf(CinematicColors.Warn, Color(0xFFFF7B54))
        else -> listOf(CinematicColors.Violet, CinematicColors.Sky)
    }
}

@Composable
private fun activeFiltersSummary(f: FilterState): String {
    val parts = mutableListOf<String>()
    when (f.ackFilter) {
        AckFilterMode.ACK_DT_ONLY -> parts += stringResource(R.string.monitor_summary_ack_dt_only)
        AckFilterMode.ALL -> parts += stringResource(R.string.monitor_summary_all)
        AckFilterMode.UNHANDLED -> {}
    }
    f.selectedSeverity?.let { parts += stringResource(R.string.monitor_summary_only_severity, it.label) }
    f.selectedMasterId?.let { parts += stringResource(R.string.monitor_summary_master, it) }
    if (f.searchQuery.isNotBlank()) parts += stringResource(R.string.monitor_summary_search, f.searchQuery)
    return stringResource(R.string.monitor_summary_active_filters, parts.joinToString(" · "))
}

private fun formatEpoch(epochSec: Long): String {
    if (epochSec <= 0L) return "--:--"
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(epochSec * 1000L))
}

@Composable
private fun formatDuration(sinceEpochSec: Long): String {
    if (sinceEpochSec <= 0L) return "--"
    val diff = ((System.currentTimeMillis() / 1000L) - sinceEpochSec).coerceAtLeast(0L)
    val mins = diff / 60L
    val hrs = mins / 60L
    val days = hrs / 24L
    return when {
        days > 0 -> stringResource(R.string.monitor_duration_days_hours, days, hrs % 24)
        hrs > 0 -> stringResource(R.string.monitor_duration_hours_minutes, hrs, mins % 60)
        mins > 0 -> stringResource(R.string.monitor_duration_minutes, mins)
        else -> stringResource(R.string.monitor_duration_seconds, diff)
    }
}
