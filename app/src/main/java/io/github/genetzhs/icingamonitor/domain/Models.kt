package io.github.genetzhs.icingamonitor.domain

import kotlinx.serialization.Serializable

enum class Severity(val rank: Int, val label: String) {
    DOWN(0, "DOWN"),
    CRITICAL(1, "CRITICAL"),
    WARNING(2, "WARNING"),
    UNKNOWN(3, "UNKNOWN")
}

@Serializable
data class MasterConfig(
    val id: String,
    val name: String,
    val host: String,
    val apiPort: Int = 5665,
    val webUrl: String,
    val versionHint: String = "Icinga2",
    val sha256Fingerprint: String = "",
    val enabled: Boolean = true,
    val notifyCriticalDownOverride: Boolean? = null,
    val notifyWarningOverride: Boolean? = null,
    val notifyUnknownOverride: Boolean? = null
)

@Serializable
data class MasterCredentials(
    val username: String = "",
    val password: String = ""
)

@Serializable
data class AlertSettings(
    val notifyCriticalDown: Boolean = true,
    val notifyWarning: Boolean = false,
    val notifyUnknown: Boolean = false,
    val ignoreAckAndDowntime: Boolean = true,
    val includeSoftStates: Boolean = false,
    val confirmationPolls: Int = 2,
    val pollIntervalMinutes: Int = 2,
    val useForegroundService: Boolean = true,
    val exclusionRegex: String = "smart|throttl|procs|iis queue|mssql connected users",
    val escalationMinutes: Int = 0,
    val minDurationMinutes: Int = 5,
    val ignoreFlapping: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val biometricLockEnabled: Boolean = false,
    val vibrateHighPriority: Boolean = true,
    val pushRelayUrl: String = "",
    /** Notify for hosts/services behind a DOWN parent (Icinga itself suppresses these). */
    val notifyUnreachable: Boolean = false,
    /** "" = follow the system language, otherwise "en" or "el". */
    val language: String = ""
)

@Serializable
data class BackupBundle(
    val version: Int = 2,
    val masters: List<MasterConfig>,
    val settings: AlertSettings,
    val credentials: Map<String, MasterCredentials> = emptyMap(),
    /** base64( salt[16] | iv[12] | AES-256-GCM(json credentials) ), key = PBKDF2-SHA256(password, salt, 210k) */
    val encryptedCredentials: String? = null
)

data class IcingaProblem(
    val key: String, // masterId + "|" + host + "!" + service
    val masterId: String,
    val masterHost: String,
    val masterWebUrl: String,
    val hostName: String,
    val serviceName: String,
    /** Icinga object name of the service (not the display name); empty for host problems. */
    val serviceObjectName: String = "",
    val isHostProblem: Boolean,
    val severity: Severity,
    val isHard: Boolean,
    val attempt: Int,
    val maxAttempts: Int,
    val isAcknowledged: Boolean,
    val inDowntime: Boolean,
    val output: String,
    val lastCheckEpochSec: Long,
    val lastStateChangeEpochSec: Long,
    val isFlapping: Boolean = false,
    /** Icinga's last_reachable == false: a parent host is down, so this is a consequence, not a cause. */
    val isUnreachable: Boolean = false
) {
    /** DOWN hosts behind a failed parent are UNREACHABLE in Icinga, not DOWN. */
    val stateLabel: String get() = if (isUnreachable && isHostProblem) "UNREACHABLE" else severity.label
    val stateTypeLabel: String get() = if (isHard) "HARD" else "SOFT"
    val attemptLabel: String get() = "$stateTypeLabel $attempt/$maxAttempts"
}

/** Options for an Icinga acknowledgement (POST /v1/actions/acknowledge-problem). */
data class AckOptions(
    val comment: String = "",
    /** Keep the ACK across state changes between non-OK states. */
    val sticky: Boolean = false,
    /** Let Icinga send its own notification about the ACK. */
    val notify: Boolean = false,
    /** Remove the ACK automatically after this many minutes; null = never. */
    val expireMinutes: Int? = null
)

/** Options for a fixed downtime starting now (POST /v1/actions/schedule-downtime). */
data class DowntimeOptions(
    val durationMinutes: Int = 60,
    val comment: String = "",
    /** Host problems only: also put all of the host's services in downtime. */
    val includeServices: Boolean = true
)

data class MasterStatus(
    val masterId: String,
    val masterHost: String,
    val isReachable: Boolean,
    val latencyMs: Long = 0,
    val error: String? = null,
    val lastSuccessEpochSec: Long = 0
)

data class PollSnapshot(
    val problems: List<IcingaProblem> = emptyList(),
    val masterStatuses: Map<String, MasterStatus> = emptyMap(),
    val lastPollEpochSec: Long = 0L,
    val isPolling: Boolean = false
)

enum class EventType { NEW, CLEARED, MASTER_DOWN, MASTER_UP }

@Serializable
data class AlertEvent(
    val id: String,
    val timestampEpochSec: Long,
    val type: EventType,
    val title: String,
    val subtitle: String,
    val masterHost: String,
    val severityLabel: String,
    /** True when this problem also raised a notification. */
    val notified: Boolean = false
)


/** Anti-flap / alert bookkeeping that must survive process death (WorkManager mode). */
@Serializable
data class KnownProblem(
    val title: String,
    val masterHost: String,
    val lastStateChangeEpochSec: Long
)

@Serializable
data class AlertState(
    val pendingNewCounts: Map<String, Int> = emptyMap(),
    val pendingClearCounts: Map<String, Int> = emptyMap(),
    val masterFailCounts: Map<String, Int> = emptyMap(),
    val alertedDownMasters: Set<String> = emptySet(),
    val escalatedKeys: Set<String> = emptySet(),
    val knownProblems: Map<String, KnownProblem> = emptyMap(),
    /** Alerted silently during quiet hours; notified when quiet hours end if still active. */
    val quietDeferredKeys: Set<String> = emptySet(),
    /** Problems currently recorded as open in the event history (any severity, notified or not). */
    val historyKeys: Set<String> = emptySet(),
    val historyPending: Map<String, Int> = emptyMap(),
    val historyClear: Map<String, Int> = emptyMap()
)
