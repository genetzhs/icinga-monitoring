package io.github.genetzhs.icingamonitor.data

import android.content.Context
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.AlertEvent
import io.github.genetzhs.icingamonitor.domain.AlertSettings
import io.github.genetzhs.icingamonitor.domain.EventType
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterStatus
import io.github.genetzhs.icingamonitor.domain.PollSnapshot
import io.github.genetzhs.icingamonitor.domain.Severity
import io.github.genetzhs.icingamonitor.service.AlertNotifier
import io.github.genetzhs.icingamonitor.widget.NagstamonWidgetProvider
import io.github.genetzhs.icingamonitor.domain.AlertState
import io.github.genetzhs.icingamonitor.domain.KnownProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

class MonitorRepository(
    context: Context,
    val settingsStore: SettingsStore
) {
    private val appContext = context.applicationContext
    val apiClient = IcingaApiClient()
    private val notifier = AlertNotifier(appContext)

    /** Events are stored pre-formatted: format them in the in-app language current at creation time. */
    private fun str(id: Int, vararg args: Any): String =
        LocaleHelper.localized(appContext).getString(id, *args)

    private val _snapshot = MutableStateFlow(PollSnapshot())
    val snapshot: StateFlow<PollSnapshot> = _snapshot.asStateFlow()

    private val pollMutex = Mutex()

    /** Debug-only: serve fictional data instead of contacting the masters. */
    @Volatile
    var demoMode = false
        private set

    suspend fun enableDemoMode() {
        demoMode = true
        settingsStore.clearEvents()
        settingsStore.appendEvents(DemoData.events(settingsStore.masters.value))
        pollAll()
    }

    // Anti-flap tracking across polls (persisted so restarts never re-fire seen alerts)
    // In WorkManager mode the process usually dies between polls, so all counters live in AlertState.
    private var hasBaseline = settingsStore.hasBaselineSaved()
    private val alertedKeys = settingsStore.loadAlertedKeys().toMutableSet()
    private val savedState = settingsStore.loadAlertState()
    private val pendingNewCounts = savedState.pendingNewCounts.toMutableMap()
    private val pendingClearCounts = savedState.pendingClearCounts.toMutableMap()
    private val escalatedKeys = savedState.escalatedKeys.toMutableSet()
    private val knownProblems = savedState.knownProblems.toMutableMap()

    // Master unreachable tracking
    private val masterFailCounts = savedState.masterFailCounts.toMutableMap()
    private val alertedDownMasters = savedState.alertedDownMasters.toMutableSet()

    private fun persistAlertState() {
        settingsStore.saveAlertState(
            AlertState(
                pendingNewCounts = pendingNewCounts.toMap(),
                pendingClearCounts = pendingClearCounts.toMap(),
                masterFailCounts = masterFailCounts.toMap(),
                alertedDownMasters = alertedDownMasters.toSet(),
                escalatedKeys = escalatedKeys.toSet(),
                knownProblems = knownProblems.toMap()
            )
        )
    }

    /**
     * Single entry point for every poll (UI, foreground service, worker, after actions).
     * Notifications are always evaluated here, so a problem first seen by a UI refresh is
     * still alerted (previously UI polls silently marked problems as already notified).
     */
    suspend fun pollAll(): PollSnapshot = withContext(Dispatchers.IO) { pollMutex.withLock {
        if (demoMode) {
            val demo = DemoData.snapshot(settingsStore.masters.value)
            _snapshot.value = demo
            return@withLock demo
        }
        _snapshot.value = _snapshot.value.copy(isPolling = true)

        val masters = settingsStore.masters.value.filter { it.enabled }
        val masterMap = masters.associateBy { it.id }
        val alertSettings = settingsStore.settings.value
        val exclusionRegex = alertSettings.exclusionRegex.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

        val results = coroutineScope {
            masters.map { master ->
                async {
                    val creds = settingsStore.getCredentials(master.id)
                    if (creds.username.isBlank() || creds.password.isBlank()) {
                        master to Result.failure<IcingaApiClient.FetchResult>(
                            IllegalStateException("Credentials not set")
                        )
                    } else {
                        master to runCatching {
                            apiClient.fetchProblems(master, creds, exclusionRegex)
                        }
                    }
                }
            }.awaitAll()
        }

        val allProblems = mutableListOf<IcingaProblem>()
        val statuses = mutableMapOf<String, MasterStatus>()

        for ((master, res) in results) {
            res.onSuccess { fetchRes ->
                allProblems += fetchRes.problems
                statuses[master.id] = MasterStatus(
                    masterId = master.id,
                    masterHost = master.host,
                    isReachable = true,
                    latencyMs = fetchRes.latencyMs,
                    lastSuccessEpochSec = System.currentTimeMillis() / 1000L
                )
            }.onFailure { err ->
                statuses[master.id] = MasterStatus(
                    masterId = master.id,
                    masterHost = master.host,
                    isReachable = false,
                    error = err.message ?: str(R.string.event_connection_failed),
                    lastSuccessEpochSec = _snapshot.value.masterStatuses[master.id]?.lastSuccessEpochSec ?: 0L
                )
            }
        }

        val sortedProblems = allProblems.sortedWith(
            compareBy<IcingaProblem> { it.severity.rank }
                .thenBy { it.lastStateChangeEpochSec }
        )

        sortedProblems.forEach {
            knownProblems[it.key] = KnownProblem(
                title = "${it.hostName} ! ${it.serviceName}",
                masterHost = it.masterHost,
                lastStateChangeEpochSec = it.lastStateChangeEpochSec
            )
        }

        val nowSec = System.currentTimeMillis() / 1000L
        val snap = PollSnapshot(
            problems = sortedProblems,
            masterStatuses = statuses,
            lastPollEpochSec = nowSec,
            isPolling = false
        )
        _snapshot.value = snap

        evaluateMasterHealth(statuses, alertSettings, nowSec)
        evaluateNotifications(sortedProblems, statuses, masterMap, alertSettings, nowSec)

        // Forget problems that are neither current nor awaiting a recovery event
        val currentKeys = sortedProblems.map { it.key }.toSet()
        knownProblems.keys.retainAll(currentKeys + alertedKeys)
        persistAlertState()

        NagstamonWidgetProvider.updateAll(appContext)
        snap
    } }

    suspend fun acknowledgeProblem(problem: IcingaProblem): Result<Unit> {
        val master = settingsStore.masters.value.firstOrNull { it.id == problem.masterId }
            ?: return Result.failure(IllegalStateException("Master not found"))
        val creds = settingsStore.getCredentials(master.id)
        val res = apiClient.acknowledgeProblem(master, creds, problem)
        if (res.isSuccess) pollAll()
        return res
    }

    suspend fun scheduleDowntime(problem: IcingaProblem, minutes: Int): Result<Unit> {
        val master = settingsStore.masters.value.firstOrNull { it.id == problem.masterId }
            ?: return Result.failure(IllegalStateException("Master not found"))
        val creds = settingsStore.getCredentials(master.id)
        val res = apiClient.scheduleDowntime(master, creds, problem, minutes)
        if (res.isSuccess) pollAll()
        return res
    }

    suspend fun rescheduleCheck(problem: IcingaProblem): Result<Unit> {
        val master = settingsStore.masters.value.firstOrNull { it.id == problem.masterId }
            ?: return Result.failure(IllegalStateException("Master not found"))
        val creds = settingsStore.getCredentials(master.id)
        val res = apiClient.rescheduleCheck(master, creds, problem)
        if (res.isSuccess) pollAll()
        return res
    }

    private fun isInQuietHours(cfg: AlertSettings): Boolean {
        if (!cfg.quietHoursEnabled) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val start = cfg.quietStartHour
        val end = cfg.quietEndHour
        return if (start <= end) {
            hour in start until end
        } else {
            hour >= start || hour < end
        }
    }

    private fun evaluateMasterHealth(
        statuses: Map<String, MasterStatus>,
        cfg: AlertSettings,
        nowSec: Long
    ) {
        val newEvents = mutableListOf<AlertEvent>()
        for ((id, st) in statuses) {
            if (st.isReachable) {
                masterFailCounts.remove(id)
                if (alertedDownMasters.remove(id)) {
                    newEvents += AlertEvent(
                        id = "mup_${id}_$nowSec",
                        timestampEpochSec = nowSec,
                        type = EventType.MASTER_UP,
                        title = st.masterHost,
                        subtitle = str(R.string.event_master_restored, st.latencyMs),
                        masterHost = st.masterHost,
                        severityLabel = "OK"
                    )
                }
            } else {
                val fails = (masterFailCounts[id] ?: 0) + 1
                masterFailCounts[id] = fails
                if (fails >= 3 && alertedDownMasters.add(id)) {
                    val errText = st.error ?: str(R.string.event_master_unreachable)
                    notifier.notifyMasterUnreachable(st.masterHost, errText)
                    apiClient.sendPushRelay(
                        cfg.pushRelayUrl,
                        str(R.string.notif_master_unreachable_title, st.masterHost),
                        errText,
                        highPriority = true
                    )
                    newEvents += AlertEvent(
                        id = "mdn_${id}_$nowSec",
                        timestampEpochSec = nowSec,
                        type = EventType.MASTER_DOWN,
                        title = st.masterHost,
                        subtitle = errText,
                        masterHost = st.masterHost,
                        severityLabel = "DOWN"
                    )
                }
            }
        }
        settingsStore.appendEvents(newEvents)
    }

    private fun filterEligible(
        problems: List<IcingaProblem>,
        masterMap: Map<String, MasterConfig>,
        cfg: AlertSettings
    ): List<IcingaProblem> =
        problems.filter { p ->
            val m = masterMap[p.masterId]
            val allowCrit = m?.notifyCriticalDownOverride ?: cfg.notifyCriticalDown
            val allowWarn = m?.notifyWarningOverride ?: cfg.notifyWarning
            val allowUnkn = m?.notifyUnknownOverride ?: cfg.notifyUnknown

            val sevOk = when (p.severity) {
                Severity.DOWN, Severity.CRITICAL -> allowCrit
                Severity.WARNING -> allowWarn
                Severity.UNKNOWN -> allowUnkn
            }
            val stateOk = cfg.includeSoftStates || p.isHard
            val ackOk = !cfg.ignoreAckAndDowntime || (!p.isAcknowledged && !p.inDowntime)
            sevOk && stateOk && ackOk
        }

    private fun evaluateNotifications(
        problems: List<IcingaProblem>,
        statuses: Map<String, MasterStatus>,
        masterMap: Map<String, MasterConfig>,
        cfg: AlertSettings,
        nowSec: Long
    ) {
        val eligible = filterEligible(problems, masterMap, cfg)
        val eligibleKeys = eligible.map { it.key }.toSet()

        if (!hasBaseline) {
            hasBaseline = true
            settingsStore.markBaselineSaved()
            alertedKeys.addAll(eligibleKeys)
            settingsStore.saveAlertedKeys(alertedKeys)
            return
        }

        val reachableMasterIds = statuses.values.filter { it.isReachable }.map { it.masterId }.toSet()
        pendingNewCounts.keys.retainAll(eligibleKeys)

        val newEvents = mutableListOf<AlertEvent>()
        val keysToRemove = mutableListOf<String>()
        for (k in alertedKeys) {
            val masterId = k.substringBefore("|")
            if (masterId !in reachableMasterIds) continue
            if (k in eligibleKeys) {
                pendingClearCounts.remove(k)
            } else {
                val clears = (pendingClearCounts[k] ?: 0) + 1
                if (clears >= 2) {
                    keysToRemove += k
                    pendingClearCounts.remove(k)
                    escalatedKeys.remove(k)
                    knownProblems.remove(k)?.let { prev ->
                        val mins = if (prev.lastStateChangeEpochSec > 0) (nowSec - prev.lastStateChangeEpochSec) / 60 else -1
                        newEvents += AlertEvent(
                            id = "clr_${k.hashCode()}_$nowSec",
                            timestampEpochSec = nowSec,
                            type = EventType.CLEARED,
                            title = prev.title,
                            subtitle = if (mins >= 0) str(R.string.event_recovered_after, mins) else str(R.string.event_recovered),
                            masterHost = prev.masterHost,
                            severityLabel = "OK"
                        )
                    }
                } else {
                    pendingClearCounts[k] = clears
                }
            }
        }
        alertedKeys.removeAll(keysToRemove.toSet())

        val muted = settingsStore.mutedKeys.value
        val quiet = isInQuietHours(cfg)
        val requiredPolls = cfg.confirmationPolls.coerceIn(1, 3)
        val toNotify = mutableListOf<IcingaProblem>()

        for (p in eligible) {
            val isMuted = (muted[p.key] ?: 0L) > nowSec
            val suppressedByQuiet = quiet && (p.severity == Severity.WARNING || p.severity == Severity.UNKNOWN)

            if (p.key in alertedKeys) {
                // Duration-based escalation / re-alert (once after escalationMinutes)
                if (cfg.escalationMinutes > 0 &&
                    !isMuted &&
                    !suppressedByQuiet &&
                    (p.severity == Severity.CRITICAL || p.severity == Severity.DOWN) &&
                    p.key !in escalatedKeys &&
                    p.lastStateChangeEpochSec > 0 &&
                    (nowSec - p.lastStateChangeEpochSec) >= cfg.escalationMinutes * 60L
                ) {
                    escalatedKeys += p.key
                    toNotify += p.copy(output = str(R.string.event_escalated_prefix, cfg.escalationMinutes) + " " + p.output)
                }
                continue
            }

            val nextCount = (pendingNewCounts[p.key] ?: 0) + 1
            val ageSec = if (p.lastStateChangeEpochSec > 0) nowSec - p.lastStateChangeEpochSec else Long.MAX_VALUE
            val tooYoung = ageSec < cfg.minDurationMinutes * 60L
            val flappingBlocked = cfg.ignoreFlapping && p.isFlapping
            if (tooYoung || flappingBlocked) {
                pendingNewCounts[p.key] = nextCount
                continue
            }
            if (nextCount >= requiredPolls) {
                pendingNewCounts.remove(p.key)
                alertedKeys += p.key
                if (!isMuted && !suppressedByQuiet) {
                    toNotify += p
                }
                newEvents += AlertEvent(
                    id = "new_${p.key.hashCode()}_$nowSec",
                    timestampEpochSec = nowSec,
                    type = EventType.NEW,
                    title = "${p.hostName} ! ${p.serviceName}",
                    subtitle = p.output,
                    masterHost = p.masterHost,
                    severityLabel = p.severity.label
                )
            } else {
                pendingNewCounts[p.key] = nextCount
            }
        }

        settingsStore.saveAlertedKeys(alertedKeys)
        settingsStore.appendEvents(newEvents)
        notifier.notifyProblems(toNotify)
        toNotify.forEach { p ->
            apiClient.sendPushRelay(
                cfg.pushRelayUrl,
                "${p.severity.label} · ${p.hostName}",
                "${p.serviceName}: ${p.output}",
                highPriority = (p.severity == Severity.CRITICAL || p.severity == Severity.DOWN)
            )
        }
    }
}
