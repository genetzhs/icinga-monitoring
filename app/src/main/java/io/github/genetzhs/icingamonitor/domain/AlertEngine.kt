package io.github.genetzhs.icingamonitor.domain

/**
 * Pure anti-flap / notification decision logic, kept free of Android so it can be unit-tested.
 * The repository owns persistence and turns decisions into notifications, events and pushes.
 * All collections are mutated in place and must be persisted by the caller after each poll.
 */
class AlertEngine(
    var hasBaseline: Boolean,
    val alertedKeys: MutableSet<String>,
    val pendingNewCounts: MutableMap<String, Int>,
    val pendingClearCounts: MutableMap<String, Int>,
    val escalatedKeys: MutableSet<String>,
    val knownProblems: MutableMap<String, KnownProblem>,
    val masterFailCounts: MutableMap<String, Int>,
    val alertedDownMasters: MutableSet<String>,
    val quietDeferredKeys: MutableSet<String> = mutableSetOf(),
    val historyKeys: MutableSet<String> = mutableSetOf(),
    val historyPending: MutableMap<String, Int> = mutableMapOf(),
    val historyClear: MutableMap<String, Int> = mutableMapOf()
) {
    data class HistoryDecision(
        val appeared: List<IcingaProblem> = emptyList(),
        val recovered: List<KnownProblem> = emptyList()
    )

    /**
     * Event history for every problem (independent of notification rules): a problem is recorded
     * after [AlertSettings.confirmationPolls] polls, and recovered after [CLEAR_POLLS] absent polls
     * of a reachable master. Must run after [evaluate] for the same poll.
     */
    fun evaluateHistory(
        problems: List<IcingaProblem>,
        reachableMasterIds: Set<String>,
        cfg: AlertSettings
    ): HistoryDecision {
        val current = problems.map { it.key }.toSet()
        historyPending.keys.retainAll(current)

        val recovered = mutableListOf<KnownProblem>()
        val gone = mutableListOf<String>()
        for (k in historyKeys) {
            if (k.substringBefore("|") !in reachableMasterIds) continue
            if (k in current) { historyClear.remove(k); continue }
            val n = (historyClear[k] ?: 0) + 1
            if (n >= CLEAR_POLLS) {
                gone += k
                historyClear.remove(k)
                knownProblems[k]?.let { recovered += it }
            } else historyClear[k] = n
        }
        historyKeys.removeAll(gone.toSet())

        val required = cfg.confirmationPolls.coerceIn(1, 3)
        val appeared = mutableListOf<IcingaProblem>()
        for (p in problems) {
            if (p.key in historyKeys) continue
            val n = (historyPending[p.key] ?: 0) + 1
            if (n >= required) {
                historyPending.remove(p.key)
                historyKeys += p.key
                appeared += p
            } else historyPending[p.key] = n
        }
        return HistoryDecision(appeared, recovered)
    }

    data class Decision(
        /** True on the very first evaluation: current problems were recorded silently. */
        val baselineTaken: Boolean = false,
        /** Problems that just passed confirmation (an event is recorded even when muted/quiet). */
        val newlyAlerted: List<IcingaProblem> = emptyList(),
        /** Subset of [newlyAlerted] that should actually notify. */
        val toNotify: List<IcingaProblem> = emptyList(),
        /** Already-alerted CRITICAL/DOWN problems that crossed the escalation threshold. */
        val escalated: List<IcingaProblem> = emptyList(),
        /** Recovered problems with what was known about them (only those with known details). */
        val cleared: List<KnownProblem> = emptyList()
    )

    data class MasterDecision(val wentDown: List<String>, val recovered: List<String>)

    fun evaluateMasters(statuses: Map<String, MasterStatus>): MasterDecision {
        val down = mutableListOf<String>()
        val up = mutableListOf<String>()
        for ((id, st) in statuses) {
            if (st.isReachable) {
                masterFailCounts.remove(id)
                if (alertedDownMasters.remove(id)) up += id
            } else {
                val fails = (masterFailCounts[id] ?: 0) + 1
                masterFailCounts[id] = fails
                if (fails >= MASTER_FAILS_BEFORE_ALERT && alertedDownMasters.add(id)) down += id
            }
        }
        return MasterDecision(down, up)
    }

    fun evaluate(
        eligible: List<IcingaProblem>,
        reachableMasterIds: Set<String>,
        cfg: AlertSettings,
        mutedUntil: Map<String, Long>,
        quiet: Boolean,
        nowSec: Long
    ): Decision {
        val eligibleKeys = eligible.map { it.key }.toSet()

        if (!hasBaseline) {
            hasBaseline = true
            alertedKeys.addAll(eligibleKeys)
            return Decision(baselineTaken = true)
        }

        pendingNewCounts.keys.retainAll(eligibleKeys)

        // Recoveries: a key must be absent for CLEAR_POLLS polls of a reachable master.
        val cleared = mutableListOf<KnownProblem>()
        val keysToRemove = mutableListOf<String>()
        for (k in alertedKeys) {
            if (k.substringBefore("|") !in reachableMasterIds) continue
            if (k in eligibleKeys) {
                pendingClearCounts.remove(k)
                continue
            }
            val clears = (pendingClearCounts[k] ?: 0) + 1
            if (clears >= CLEAR_POLLS) {
                keysToRemove += k
                pendingClearCounts.remove(k)
                escalatedKeys.remove(k)
                knownProblems[k]?.let { cleared += it }
            } else {
                pendingClearCounts[k] = clears
            }
        }
        alertedKeys.removeAll(keysToRemove.toSet())
        quietDeferredKeys.retainAll(alertedKeys)

        val requiredPolls = cfg.confirmationPolls.coerceIn(1, 3)
        val newly = mutableListOf<IcingaProblem>()
        val notify = mutableListOf<IcingaProblem>()
        val escalated = mutableListOf<IcingaProblem>()

        for (p in eligible) {
            val isMuted = (mutedUntil[p.key] ?: 0L) > nowSec
            val suppressedByQuiet = quiet && (p.severity == Severity.WARNING || p.severity == Severity.UNKNOWN)

            if (p.key in alertedKeys) {
                // Deferred by quiet hours and still a problem: notify now that quiet hours are over.
                if (!quiet && quietDeferredKeys.remove(p.key) && !isMuted) {
                    notify += p
                    continue
                }
                if (cfg.escalationMinutes > 0 &&
                    !isMuted && !suppressedByQuiet &&
                    (p.severity == Severity.CRITICAL || p.severity == Severity.DOWN) &&
                    p.key !in escalatedKeys &&
                    p.lastStateChangeEpochSec > 0 &&
                    nowSec - p.lastStateChangeEpochSec >= cfg.escalationMinutes * 60L
                ) {
                    escalatedKeys += p.key
                    escalated += p
                }
                continue
            }

            val nextCount = (pendingNewCounts[p.key] ?: 0) + 1
            val ageSec = if (p.lastStateChangeEpochSec > 0) nowSec - p.lastStateChangeEpochSec else Long.MAX_VALUE
            val tooYoung = ageSec < cfg.minDurationMinutes * 60L
            val flappingBlocked = cfg.ignoreFlapping && p.isFlapping
            if (tooYoung || flappingBlocked || nextCount < requiredPolls) {
                pendingNewCounts[p.key] = nextCount
                continue
            }
            pendingNewCounts.remove(p.key)
            alertedKeys += p.key
            newly += p
            if (suppressedByQuiet) quietDeferredKeys += p.key
            else if (!isMuted) notify += p
        }

        return Decision(newlyAlerted = newly, toNotify = notify, escalated = escalated, cleared = cleared)
    }

    companion object {
        const val CLEAR_POLLS = 2
        const val MASTER_FAILS_BEFORE_ALERT = 3

        fun filterEligible(
            problems: List<IcingaProblem>,
            masterMap: Map<String, MasterConfig>,
            cfg: AlertSettings
        ): List<IcingaProblem> = problems.filter { p ->
            val m = masterMap[p.masterId]
            val sevOk = when (p.severity) {
                Severity.DOWN, Severity.CRITICAL -> m?.notifyCriticalDownOverride ?: cfg.notifyCriticalDown
                Severity.WARNING -> m?.notifyWarningOverride ?: cfg.notifyWarning
                Severity.UNKNOWN -> m?.notifyUnknownOverride ?: cfg.notifyUnknown
            }
            val stateOk = cfg.includeSoftStates || p.isHard
            val ackOk = !cfg.ignoreAckAndDowntime || (!p.isAcknowledged && !p.inDowntime)
            val reachOk = cfg.notifyUnreachable || !p.isUnreachable
            sevOk && stateOk && ackOk && reachOk
        }

        fun isInQuietHours(cfg: AlertSettings, hour: Int): Boolean {
            if (!cfg.quietHoursEnabled) return false
            val start = cfg.quietStartHour
            val end = cfg.quietEndHour
            return if (start <= end) hour in start until end else hour >= start || hour < end
        }
    }
}
