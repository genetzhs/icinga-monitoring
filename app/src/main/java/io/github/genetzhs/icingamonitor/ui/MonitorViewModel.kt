package io.github.genetzhs.icingamonitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.genetzhs.icingamonitor.NagstamonApp
import io.github.genetzhs.icingamonitor.domain.AlertSettings
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterCredentials
import io.github.genetzhs.icingamonitor.domain.MasterStatus
import io.github.genetzhs.icingamonitor.domain.Severity
import io.github.genetzhs.icingamonitor.service.MonitorForegroundService
import io.github.genetzhs.icingamonitor.service.MonitorWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AckFilterMode(val label: String) {
    UNHANDLED("Unhandled"),
    ALL("All"),
    ACK_DT_ONLY("Ack / DT")
}

data class FilterState(
    val selectedMasterId: String? = null,
    val selectedSeverity: Severity? = null,
    val searchQuery: String = "",
    val ackFilter: AckFilterMode = AckFilterMode.UNHANDLED,
    val hardOnly: Boolean = true,
    val hideMuted: Boolean = true
)

data class MonitorUiState(
    val masters: List<MasterConfig> = emptyList(),
    val alertSettings: AlertSettings = AlertSettings(),
    val masterStatuses: Map<String, MasterStatus> = emptyMap(),
    val filteredProblems: List<IcingaProblem> = emptyList(),
    val mutedKeys: Map<String, Long> = emptyMap(),
    val events: List<io.github.genetzhs.icingamonitor.domain.AlertEvent> = emptyList(),
    val countByMaster: Map<String, Int> = emptyMap(),
    val countDown: Int = 0,
    val countCrit: Int = 0,
    val countWarn: Int = 0,
    val countUnkn: Int = 0,
    val ackDtCount: Int = 0,
    val totalActiveCount: Int = 0,
    val heroCriticalHardCount: Int = 0,
    val lastPollEpochSec: Long = 0L,
    val isPolling: Boolean = false,
    val filter: FilterState = FilterState(),
    val anyCredentialsMissing: Boolean = false,
    val isDemo: Boolean = false
)

class MonitorViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NagstamonApp
    private val repo = app.repository
    private val store = app.settingsStore

    private val uiPrefs = application.getSharedPreferences("nagstamon_ui_filters", android.content.Context.MODE_PRIVATE)

    private val filterFlow = MutableStateFlow(loadFilter())

    private fun loadFilter(): FilterState = FilterState(
        selectedMasterId = uiPrefs.getString("master", null),
        selectedSeverity = uiPrefs.getString("severity", null)
            ?.let { s -> runCatching { Severity.valueOf(s) }.getOrNull() },
        searchQuery = "",
        ackFilter = uiPrefs.getString("ack", null)
            ?.let { s -> runCatching { AckFilterMode.valueOf(s) }.getOrNull() }
            ?: AckFilterMode.UNHANDLED,
        hardOnly = uiPrefs.getBoolean("hardOnly", true),
        hideMuted = uiPrefs.getBoolean("hideMuted", true)
    )

    private fun saveFilter(f: FilterState) {
        uiPrefs.edit()
            .putString("master", f.selectedMasterId)
            .putString("severity", f.selectedSeverity?.name)
            .putString("ack", f.ackFilter.name)
            .putBoolean("hardOnly", f.hardOnly)
            .putBoolean("hideMuted", f.hideMuted)
            .apply()
    }

    private val _testResult = MutableStateFlow<Map<String, String>>(emptyMap())
    val testResult: StateFlow<Map<String, String>> = _testResult

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage

    private val _countdownSeconds = MutableStateFlow(store.settings.value.pollIntervalMinutes.coerceIn(1, 15) * 60)
    val countdownSeconds: StateFlow<Int> = _countdownSeconds

    val uiState: StateFlow<MonitorUiState> = combine(
        store.masters,
        store.settings,
        repo.snapshot,
        filterFlow,
        store.mutedKeys,
        store.events
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val masters = values[0] as List<MasterConfig>
        val settings = values[1] as AlertSettings
        val snap = values[2] as io.github.genetzhs.icingamonitor.domain.PollSnapshot
        val filter = values[3] as FilterState
        @Suppress("UNCHECKED_CAST")
        val muted = values[4] as Map<String, Long>
        @Suppress("UNCHECKED_CAST")
        val events = values[5] as List<io.github.genetzhs.icingamonitor.domain.AlertEvent>

        val nowSec = System.currentTimeMillis() / 1000L
        val activeMuted = muted.filterValues { it > nowSec }

        val base = snap.problems
            .filter {
                when (filter.ackFilter) {
                    AckFilterMode.UNHANDLED -> !it.isAcknowledged && !it.inDowntime
                    AckFilterMode.ALL -> true
                    AckFilterMode.ACK_DT_ONLY -> it.isAcknowledged || it.inDowntime
                }
            }
            .filter { !filter.hardOnly || it.isHard }
            .filter { !filter.hideMuted || it.key !in activeMuted }

        val ackDtCount = snap.problems.count { it.isAcknowledged || it.inDowntime }

        val byMasterCounts = masters.associate { m ->
            m.id to base.count {
                it.masterId == m.id && (it.severity == Severity.CRITICAL || it.severity == Severity.DOWN)
            }
        }

        val byMaster = if (filter.selectedMasterId != null) {
            base.filter { it.masterId == filter.selectedMasterId }
        } else {
            base
        }

        val filtered = byMaster
            .filter { filter.selectedSeverity == null || it.severity == filter.selectedSeverity }
            .filter { p ->
                val q = filter.searchQuery.trim()
                if (q.isEmpty()) true
                else p.hostName.contains(q, ignoreCase = true) ||
                    p.serviceName.contains(q, ignoreCase = true) ||
                    p.output.contains(q, ignoreCase = true)
            }

        val missingCreds = masters.any { m ->
            m.enabled && store.getCredentials(m.id).let { it.username.isBlank() || it.password.isBlank() }
        }

        val heroCritHard = snap.problems.count {
            it.isHard && !it.isAcknowledged && !it.inDowntime &&
                (it.severity == Severity.CRITICAL || it.severity == Severity.DOWN) &&
                (filter.selectedMasterId == null || it.masterId == filter.selectedMasterId)
        }

        MonitorUiState(
            masters = masters,
            alertSettings = settings,
            masterStatuses = snap.masterStatuses,
            filteredProblems = filtered,
            mutedKeys = activeMuted,
            events = events,
            countByMaster = byMasterCounts,
            countDown = byMaster.count { it.severity == Severity.DOWN },
            countCrit = byMaster.count { it.severity == Severity.CRITICAL },
            countWarn = byMaster.count { it.severity == Severity.WARNING },
            countUnkn = byMaster.count { it.severity == Severity.UNKNOWN },
            ackDtCount = ackDtCount,
            totalActiveCount = byMaster.size,
            heroCriticalHardCount = heroCritHard,
            lastPollEpochSec = snap.lastPollEpochSec,
            isPolling = snap.isPolling,
            filter = filter,
            anyCredentialsMissing = missingCreds && !repo.demoMode,
            isDemo = repo.demoMode
        )
    }
        // getCredentials() decrypts via the Keystore: keep it (and the filtering) off the main thread
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MonitorUiState())

    init {
        viewModelScope.launch {
            filterFlow.collect { saveFilter(it) }
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (!store.secureStorageAvailable) {
                _actionMessage.value = "Το Keystore δεν λειτουργεί: τα credentials κρατιούνται μόνο μέχρι να κλείσει η εφαρμογή"
            }
        }
        refreshNow()
        applyBackgroundSchedule(store.settings.value)
        startCountdownTicker()
    }

    private fun startCountdownTicker() {
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(1000L)
                // Count down from the last poll of ANY source (service, worker, UI), and only poll
                // when it is really due, so the UI never doubles the foreground service's polling.
                val totalSec = store.settings.value.pollIntervalMinutes.coerceIn(1, 15) * 60
                val snap = repo.snapshot.value
                val nowSec = System.currentTimeMillis() / 1000L
                val remaining = if (snap.lastPollEpochSec > 0) {
                    (snap.lastPollEpochSec + totalSec - nowSec).toInt()
                } else 0
                if (remaining <= 0 && !snap.isPolling) {
                    _countdownSeconds.value = totalSec
                    repo.pollAll()
                } else {
                    _countdownSeconds.value = remaining.coerceIn(0, totalSec)
                }
            }
        }
    }

    fun refreshNow() {
        val totalSec = store.settings.value.pollIntervalMinutes.coerceIn(1, 15) * 60
        _countdownSeconds.value = totalSec
        viewModelScope.launch {
            repo.pollAll()
        }
    }

    fun toggleMasterFilter(masterId: String) {
        filterFlow.value = filterFlow.value.let {
            it.copy(selectedMasterId = if (it.selectedMasterId == masterId) null else masterId)
        }
    }

    fun toggleSeverityFilter(sev: Severity) {
        filterFlow.value = filterFlow.value.let {
            it.copy(selectedSeverity = if (it.selectedSeverity == sev) null else sev)
        }
    }

    fun setSearch(q: String) {
        filterFlow.value = filterFlow.value.copy(searchQuery = q)
    }

    fun cycleAckFilter() {
        val next = when (filterFlow.value.ackFilter) {
            AckFilterMode.UNHANDLED -> AckFilterMode.ACK_DT_ONLY
            AckFilterMode.ACK_DT_ONLY -> AckFilterMode.ALL
            AckFilterMode.ALL -> AckFilterMode.UNHANDLED
        }
        filterFlow.value = filterFlow.value.copy(ackFilter = next)
    }

    private val _requestedProblem = MutableStateFlow<IcingaProblem?>(null)
    /** Problem to open in the detail sheet, set when the user taps its notification. */
    val requestedProblem: StateFlow<IcingaProblem?> = _requestedProblem

    fun openProblemFromNotification(key: String) {
        viewModelScope.launch {
            val found = repo.snapshot.value.problems.firstOrNull { it.key == key }
                ?: repo.pollAll().problems.firstOrNull { it.key == key }
            if (found != null) _requestedProblem.value = found
            else _actionMessage.value = "Το πρόβλημα έχει ήδη αποκατασταθεί"
        }
    }

    fun requestedProblemShown() {
        _requestedProblem.value = null
    }

    fun clearActionMessage() {
        _actionMessage.value = null
    }

    fun showMessage(msg: String) {
        _actionMessage.value = msg
    }

    fun ackProblem(problem: IcingaProblem) {
        viewModelScope.launch {
            val res = repo.acknowledgeProblem(problem)
            _actionMessage.value = res.fold(
                onSuccess = { "Acknowledged ${problem.hostName}" },
                onFailure = { "ACK failed: ${it.message}" }
            )
        }
    }

    fun downtimeProblem(problem: IcingaProblem, minutes: Int = 60) {
        viewModelScope.launch {
            val res = repo.scheduleDowntime(problem, minutes)
            _actionMessage.value = res.fold(
                onSuccess = { "Downtime ${minutes}m set on ${problem.hostName}" },
                onFailure = { "Downtime failed: ${it.message}" }
            )
        }
    }

    fun recheckProblem(problem: IcingaProblem) {
        viewModelScope.launch {
            val res = repo.rescheduleCheck(problem)
            _actionMessage.value = res.fold(
                onSuccess = { "Recheck triggered for ${problem.hostName}" },
                onFailure = { "Recheck failed: ${it.message}" }
            )
        }
    }

    fun exportBackupJson(password: String): String = store.exportBackupJson(password)

    fun backupNeedsPassword(raw: String): Boolean = store.backupNeedsPassword(raw)

    fun importBackupJson(raw: String, password: String) {
        val res = store.importBackupJson(raw, password)
        _actionMessage.value = res.fold(
            onSuccess = {
                applyBackgroundSchedule(store.settings.value)
                refreshNow()
                "Backup restored"
            },
            onFailure = { "Restore failed: ${it.message}" }
        )
    }

    fun toggleHardOnly() {
        filterFlow.value = filterFlow.value.copy(hardOnly = !filterFlow.value.hardOnly)
    }

    fun toggleHideMuted() {
        filterFlow.value = filterFlow.value.copy(hideMuted = !filterFlow.value.hideMuted)
    }

    fun muteProblem(key: String, hours: Int) {
        store.muteKey(key, hours)
    }

    fun unmuteProblem(key: String) {
        store.unmuteKey(key)
    }

    fun clearEvents() {
        store.clearEvents()
    }

    fun resetFilters() {
        filterFlow.value = FilterState()
    }

    fun updateAlertSettings(updated: AlertSettings) {
        store.updateAlertSettings(updated)
        val totalSec = updated.pollIntervalMinutes.coerceIn(1, 15) * 60
        _countdownSeconds.value = totalSec
        applyBackgroundSchedule(updated)
    }

    fun getCredentials(masterId: String): MasterCredentials = store.getCredentials(masterId)

    fun saveMasterAndCredentials(master: MasterConfig, creds: MasterCredentials) {
        store.updateMaster(master)
        store.saveCredentials(master.id, creds)
        refreshNow()
    }

    fun testMasterConnection(master: MasterConfig, creds: MasterCredentials) {
        viewModelScope.launch {
            _testResult.value = _testResult.value + (master.id to "Testing…")
            val res = repo.apiClient.testConnection(master, creds)
            val msg = res.fold(
                onSuccess = { ms -> "OK · ${ms}ms" },
                onFailure = { err -> "ERR: ${err.message ?: "failed"}" }
            )
            _testResult.value = _testResult.value + (master.id to msg)
        }
    }

    fun fetchFingerprint(master: MasterConfig, onFetched: (String) -> Unit) {
        viewModelScope.launch {
            _testResult.value = _testResult.value + (master.id to "Fetching cert…")
            val res = repo.apiClient.fetchCertificateSha256(master.host, master.apiPort)
            res.fold(
                onSuccess = { fp ->
                    onFetched(fp)
                    _testResult.value = _testResult.value + (master.id to "Cert fetched — confirm, then save")
                },
                onFailure = { err ->
                    _testResult.value = _testResult.value + (master.id to "Cert ERR: ${err.message}")
                }
            )
        }
    }

    fun sendTestNotification() {
        val sample = IcingaProblem(
            key = "test|test-host.example.com!Test_Alert",
            masterId = store.masters.value.firstOrNull()?.id ?: "master1",
            masterHost = store.masters.value.firstOrNull()?.host ?: "icinga-master.example.com",
            masterWebUrl = store.masters.value.firstOrNull()?.webUrl ?: "",
            hostName = "test-host.example.com",
            serviceName = "Test_Notification",
            isHostProblem = false,
            severity = Severity.CRITICAL,
            isHard = true,
            attempt = 3,
            maxAttempts = 3,
            isAcknowledged = false,
            inDowntime = false,
            output = "CRITICAL - Test alert from Nagstamon Mobile Settings",
            lastCheckEpochSec = System.currentTimeMillis() / 1000L,
            lastStateChangeEpochSec = System.currentTimeMillis() / 1000L
        )
        io.github.genetzhs.icingamonitor.service.AlertNotifier(app).notifyProblem(sample)
    }

    private fun applyBackgroundSchedule(cfg: AlertSettings) {
        if (cfg.useForegroundService) {
            MonitorWorker.cancel(app)
            MonitorForegroundService.start(app)
        } else {
            MonitorForegroundService.stop(app)
            MonitorWorker.schedule(app)
        }
    }
}
