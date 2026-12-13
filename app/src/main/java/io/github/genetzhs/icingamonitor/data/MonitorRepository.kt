package io.github.genetzhs.icingamonitor.data

import android.content.Context
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.AlertEngine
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
    private val engine = settingsStore.loadAlertState().let { saved ->
        AlertEngine(
            hasBaseline = settingsStore.hasBaselineSaved(),
            alertedKeys = settingsStore.loadAlertedKeys().toMutableSet(),
            pendingNewCounts = saved.pendingNewCounts.toMutableMap(),
            pendingClearCounts = saved.pendingClearCounts.toMutableMap(),
            escalatedKeys = saved.escalatedKeys.toMutableSet(),
            knownProblems = saved.knownProblems.toMutableMap(),
            masterFailCounts = saved.masterFailCounts.toMutableMap(),
            alertedDownMasters = saved.alertedDownMasters.toMutableSet(),
            quietDeferredKeys = saved.quietDeferredKeys.toMutableSet(),
            historyKeys = saved.historyKeys.toMutableSet(),
            historyPending = saved.historyPending.toMutableMap(),
            historyClear = saved.historyClear.toMutableMap()
        )
    }

    /** masterId -> may the API user acknowledge (checked once per process; unknown = allowed). */
    private val ackPermission = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun canAcknowledge(masterId: String): Boolean = ackPermission[masterId] ?: true

    private fun persistAlertState() {
        settingsStore.saveAlertedKeys(engine.alertedKeys)
        settingsStore.saveAlertState(
            AlertState(
                pendingNewCounts = engine.pendingNewCounts.toMap(),
                pendingClearCounts = engine.pendingClearCounts.toMap(),
                masterFailCounts = engine.masterFailCounts.toMap(),
                alertedDownMasters = engine.alertedDownMasters.toSet(),
                escalatedKeys = engine.escalatedKeys.toSet(),
                knownProblems = engine.knownProblems.toMap(),
                quietDeferredKeys = engine.quietDeferredKeys.toSet(),
                historyKeys = engine.historyKeys.toSet(),
                historyPending = engine.historyPending.toMap(),
                historyClear = engine.historyClear.toMap()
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
                        val res = runCatching { apiClient.fetchProblems(master, creds, exclusionRegex) }
                        if (res.isSuccess && !ackPermission.containsKey(master.id)) {
                            apiClient.canAcknowledge(master, creds)?.let { ackPermission[master.id] = it }
                        }
                        master to res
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
            engine.knownProblems[it.key] = KnownProblem(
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
        engine.knownProblems.keys.retainAll(currentKeys + engine.alertedKeys + engine.historyKeys)
        persistAlertState()

        NagstamonWidgetProvider.updateAll(appContext)
        snap
    } }

    suspend fun acknowledgeProblem(
        problem: IcingaProblem,
        options: io.github.genetzhs.icingamonitor.domain.AckOptions = io.github.genetzhs.icingamonitor.domain.AckOptions()
    ): Result<Unit> {
        val master = settingsStore.masters.value.firstOrNull { it.id == problem.masterId }
            ?: return Result.failure(IllegalStateException("Master not found"))
        val creds = settingsStore.getCredentials(master.id)
        val res = apiClient.acknowledgeProblem(master, creds, problem, options)
        if (res.isSuccess) pollAll()
        return res
    }

    suspend fun scheduleDowntime(
        problem: IcingaProblem,
        options: io.github.genetzhs.icingamonitor.domain.DowntimeOptions
    ): Result<Unit> {
        val master = settingsStore.masters.value.firstOrNull { it.id == problem.masterId }
            ?: return Result.failure(IllegalStateException("Master not found"))
        val creds = settingsStore.getCredentials(master.id)
        val res = apiClient.scheduleDowntime(master, creds, problem, options)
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

    private fun evaluateMasterHealth(
        statuses: Map<String, MasterStatus>,
        cfg: AlertSettings,
        nowSec: Long
    ) {
        val decision = engine.evaluateMasters(statuses)
        val newEvents = mutableListOf<AlertEvent>()
        for (id in decision.recovered) {
            val st = statuses.getValue(id)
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
        for (id in decision.wentDown) {
            val st = statuses.getValue(id)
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
        settingsStore.appendEvents(newEvents)
    }

    private fun evaluateNotifications(
        problems: List<IcingaProblem>,
        statuses: Map<String, MasterStatus>,
        masterMap: Map<String, MasterConfig>,
        cfg: AlertSettings,
        nowSec: Long
    ) {
        val decision = engine.evaluate(
            eligible = AlertEngine.filterEligible(problems, masterMap, cfg),
            reachableMasterIds = statuses.values.filter { it.isReachable }.map { it.masterId }.toSet(),
            cfg = cfg,
            mutedUntil = settingsStore.mutedKeys.value,
            quiet = AlertEngine.isInQuietHours(cfg, Calendar.getInstance().get(Calendar.HOUR_OF_DAY)),
            nowSec = nowSec
        )
        val history = engine.evaluateHistory(
            problems,
            statuses.values.filter { it.isReachable }.map { it.masterId }.toSet(),
            cfg
        )
        val notifiedKeys = decision.toNotify.map { it.key }.toSet()
        val newEvents = mutableListOf<AlertEvent>()
        history.recovered.forEach { prev ->
            val mins = if (prev.lastStateChangeEpochSec > 0) (nowSec - prev.lastStateChangeEpochSec) / 60 else -1
            newEvents += AlertEvent(
                id = "clr_${prev.title.hashCode()}_$nowSec",
                timestampEpochSec = nowSec,
                type = EventType.CLEARED,
                title = prev.title,
                subtitle = if (mins >= 0) str(R.string.event_recovered_after, mins) else str(R.string.event_recovered),
                masterHost = prev.masterHost,
                severityLabel = "OK"
            )
        }
        history.appeared.forEach { p ->
            newEvents += AlertEvent(
                id = "new_${p.key.hashCode()}_$nowSec",
                timestampEpochSec = nowSec,
                type = EventType.NEW,
                title = "${p.hostName} ! ${p.serviceName}",
                subtitle = p.output,
                masterHost = p.masterHost,
                severityLabel = p.stateLabel,
                notified = p.key in notifiedKeys
            )
        }
        settingsStore.appendEvents(newEvents)
        if (decision.baselineTaken) {
            settingsStore.markBaselineSaved()
            return
        }

        val toNotify = decision.toNotify + decision.escalated.map {
            it.copy(output = str(R.string.event_escalated_prefix, cfg.escalationMinutes) + " " + it.output)
        }
        settingsStore.markEventsNotified(decision.toNotify.map { "${it.hostName} ! ${it.serviceName}" }.toSet())
        notifier.notifyProblems(toNotify, ::canAcknowledge)
        toNotify.forEach { p ->
            apiClient.sendPushRelay(
                cfg.pushRelayUrl,
                "${p.stateLabel} · ${p.hostName}",
                "${p.serviceName}: ${p.output}",
                highPriority = (p.severity == Severity.CRITICAL || p.severity == Severity.DOWN)
            )
        }
    }
}
