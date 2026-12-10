package io.github.genetzhs.icingamonitor.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AlertEngineTest {

    private val now = 1_000_000L
    private val m1 = "m1"
    private val reachable = setOf(m1)
    /** confirmation 2 polls, no min duration, escalation off */
    private val cfg = AlertSettings(confirmationPolls = 2, minDurationMinutes = 0, escalationMinutes = 0)

    private lateinit var engine: AlertEngine

    private fun newEngine(hasBaseline: Boolean = true) = AlertEngine(
        hasBaseline = hasBaseline,
        alertedKeys = mutableSetOf(),
        pendingNewCounts = mutableMapOf(),
        pendingClearCounts = mutableMapOf(),
        escalatedKeys = mutableSetOf(),
        knownProblems = mutableMapOf(),
        masterFailCounts = mutableMapOf(),
        alertedDownMasters = mutableSetOf()
    )

    private fun problem(
        service: String = "disk",
        severity: Severity = Severity.CRITICAL,
        changedAgoSec: Long = 3600,
        hard: Boolean = true,
        ack: Boolean = false,
        flapping: Boolean = false,
        master: String = m1,
        unreachable: Boolean = false
    ) = IcingaProblem(
        key = "$master|web01!$service",
        masterId = master,
        masterHost = "icinga.$master",
        masterWebUrl = "",
        hostName = "web01",
        serviceName = service,
        isHostProblem = false,
        severity = severity,
        isHard = hard,
        attempt = 3,
        maxAttempts = 3,
        isAcknowledged = ack,
        inDowntime = false,
        output = "out",
        lastCheckEpochSec = now,
        lastStateChangeEpochSec = now - changedAgoSec,
        isFlapping = flapping,
        isUnreachable = unreachable
    )

    private fun poll(
        vararg problems: IcingaProblem,
        settings: AlertSettings = cfg,
        muted: Map<String, Long> = emptyMap(),
        quiet: Boolean = false,
        at: Long = now,
        masters: Set<String> = reachable
    ) = engine.evaluate(problems.toList(), masters, settings, muted, quiet, at)

    @Before fun setUp() { engine = newEngine() }

    @Test fun `first evaluation takes a silent baseline`() {
        engine = newEngine(hasBaseline = false)
        val d = poll(problem())
        assertTrue(d.baselineTaken)
        assertTrue(d.toNotify.isEmpty())
        // the existing problem never alerts later either
        assertTrue(poll(problem()).toNotify.isEmpty())
        assertTrue(poll(problem()).toNotify.isEmpty())
    }

    @Test fun `new problem needs the configured number of confirmation polls`() {
        assertTrue(poll(problem()).toNotify.isEmpty())
        assertEquals(1, poll(problem()).toNotify.size)
        // and alerts only once
        assertTrue(poll(problem()).toNotify.isEmpty())
    }

    @Test fun `single confirmation poll alerts immediately`() {
        assertEquals(1, poll(problem(), settings = cfg.copy(confirmationPolls = 1)).toNotify.size)
    }

    @Test fun `a blip that disappears between polls never alerts`() {
        poll(problem())
        poll()
        assertTrue(poll(problem()).toNotify.isEmpty())
    }

    @Test fun `problems younger than min duration wait`() {
        val s = cfg.copy(confirmationPolls = 1, minDurationMinutes = 5)
        assertTrue(poll(problem(changedAgoSec = 60), settings = s).toNotify.isEmpty())
        assertEquals(1, poll(problem(changedAgoSec = 301), settings = s).toNotify.size)
    }

    @Test fun `flapping is ignored when configured`() {
        val s = cfg.copy(confirmationPolls = 1, ignoreFlapping = true)
        assertTrue(poll(problem(flapping = true), settings = s).toNotify.isEmpty())
        assertEquals(1, poll(problem(flapping = true), settings = s.copy(ignoreFlapping = false)).toNotify.size)
    }

    @Test fun `muted problem records an event but does not notify`() {
        val s = cfg.copy(confirmationPolls = 1)
        val p = problem()
        val d = poll(p, settings = s, muted = mapOf(p.key to now + 3600))
        assertEquals(1, d.newlyAlerted.size)
        assertTrue(d.toNotify.isEmpty())
    }

    @Test fun `expired mute does not suppress`() {
        val p = problem()
        val d = poll(p, settings = cfg.copy(confirmationPolls = 1), muted = mapOf(p.key to now - 1))
        assertEquals(1, d.toNotify.size)
    }

    @Test fun `quiet hours suppress warnings but not criticals`() {
        val s = cfg.copy(confirmationPolls = 1, notifyWarning = true)
        val d = poll(problem("cpu", Severity.WARNING), problem("disk", Severity.CRITICAL), settings = s, quiet = true)
        assertEquals(listOf("disk"), d.toNotify.map { it.serviceName })
        assertEquals(2, d.newlyAlerted.size)
    }

    @Test fun `recovery needs two absent polls and reports duration info`() {
        val s = cfg.copy(confirmationPolls = 1)
        val p = problem()
        engine.knownProblems[p.key] = KnownProblem("web01 ! disk", "icinga.m1", now - 3600)
        poll(p, settings = s)
        assertTrue(poll(settings = s).cleared.isEmpty())
        val d = poll(settings = s)
        assertEquals(1, d.cleared.size)
        assertFalse(p.key in engine.alertedKeys)
    }

    @Test fun `problem returning before clear confirmation keeps alert state`() {
        val s = cfg.copy(confirmationPolls = 1)
        poll(problem(), settings = s)
        poll(settings = s)
        val d = poll(problem(), settings = s)
        assertTrue(d.toNotify.isEmpty())
        assertTrue(engine.pendingClearCounts.isEmpty())
    }

    @Test fun `unreachable master never clears its problems`() {
        val s = cfg.copy(confirmationPolls = 1)
        poll(problem(), settings = s)
        repeat(5) { poll(settings = s, masters = emptySet()) }
        assertTrue("m1|web01!disk" in engine.alertedKeys)
    }

    @Test fun `escalation fires once after threshold for criticals`() {
        val s = cfg.copy(confirmationPolls = 1, escalationMinutes = 30)
        poll(problem(changedAgoSec = 60), settings = s)
        assertTrue(poll(problem(changedAgoSec = 60), settings = s).escalated.isEmpty())
        assertEquals(1, poll(problem(changedAgoSec = 1801), settings = s).escalated.size)
        assertTrue(poll(problem(changedAgoSec = 4000), settings = s).escalated.isEmpty())
    }

    @Test fun `escalation never fires for warnings`() {
        val s = cfg.copy(confirmationPolls = 1, escalationMinutes = 30, notifyWarning = true)
        poll(problem(severity = Severity.WARNING), settings = s)
        assertTrue(poll(problem(severity = Severity.WARNING, changedAgoSec = 9999), settings = s).escalated.isEmpty())
    }

    @Test fun `state survives a process restart`() {
        poll(problem())
        // simulate WorkManager killing the process: rebuild from the persisted collections
        engine = AlertEngine(
            true, engine.alertedKeys.toMutableSet(), engine.pendingNewCounts.toMutableMap(),
            engine.pendingClearCounts.toMutableMap(), engine.escalatedKeys.toMutableSet(),
            engine.knownProblems.toMutableMap(), engine.masterFailCounts.toMutableMap(),
            engine.alertedDownMasters.toMutableSet()
        )
        assertEquals(1, poll(problem()).toNotify.size)
    }

    @Test fun `master alerts after three failures and recovers once`() {
        val down = mapOf(m1 to MasterStatus(m1, "icinga.m1", isReachable = false))
        val up = mapOf(m1 to MasterStatus(m1, "icinga.m1", isReachable = true))
        assertTrue(engine.evaluateMasters(down).wentDown.isEmpty())
        assertTrue(engine.evaluateMasters(down).wentDown.isEmpty())
        assertEquals(listOf(m1), engine.evaluateMasters(down).wentDown)
        assertTrue(engine.evaluateMasters(down).wentDown.isEmpty())
        assertEquals(listOf(m1), engine.evaluateMasters(up).recovered)
        assertTrue(engine.evaluateMasters(up).recovered.isEmpty())
    }

    @Test fun `eligibility honours severity, soft, ack and master overrides`() {
        val base = AlertSettings()
        val ps = listOf(
            problem("crit"),
            problem("warn", Severity.WARNING),
            problem("soft", hard = false),
            problem("acked", ack = true),
            problem("other", master = "m2")
        )
        val masters = mapOf("m2" to MasterConfig(id = "m2", name = "h", host = "h", webUrl = "", notifyCriticalDownOverride = false))
        assertEquals(listOf("crit"), AlertEngine.filterEligible(ps, masters, base).map { it.serviceName })
    }

    @Test fun `quiet hours wrap around midnight`() {
        val s = AlertSettings(quietHoursEnabled = true, quietStartHour = 23, quietEndHour = 7)
        assertTrue(AlertEngine.isInQuietHours(s, 23))
        assertTrue(AlertEngine.isInQuietHours(s, 3))
        assertFalse(AlertEngine.isInQuietHours(s, 7))
        assertFalse(AlertEngine.isInQuietHours(s, 12))
        assertFalse(AlertEngine.isInQuietHours(s.copy(quietHoursEnabled = false), 3))
    }

    @Test fun `warning held during quiet hours notifies once they end`() {
        val s = cfg.copy(confirmationPolls = 1, notifyWarning = true)
        val w = problem("cpu", Severity.WARNING)
        assertTrue(poll(w, settings = s, quiet = true).toNotify.isEmpty())
        assertTrue(poll(w, settings = s, quiet = true).toNotify.isEmpty())
        assertEquals(1, poll(w, settings = s, quiet = false).toNotify.size)
        assertTrue(poll(w, settings = s, quiet = false).toNotify.isEmpty())
    }

    @Test fun `warning that recovers during quiet hours never notifies`() {
        val s = cfg.copy(confirmationPolls = 1, notifyWarning = true)
        poll(problem("cpu", Severity.WARNING), settings = s, quiet = true)
        poll(settings = s, quiet = true)
        poll(settings = s, quiet = true)
        assertTrue(engine.quietDeferredKeys.isEmpty())
        assertTrue(poll(settings = s).toNotify.isEmpty())
    }

    @Test fun `unreachable objects are not eligible unless enabled`() {
        val ps = listOf(problem("a", unreachable = true), problem("b"))
        assertEquals(listOf("b"), AlertEngine.filterEligible(ps, emptyMap(), AlertSettings()).map { it.serviceName })
        assertEquals(2, AlertEngine.filterEligible(ps, emptyMap(), AlertSettings(notifyUnreachable = true)).size)
    }

    @Test fun `history records every problem, not just notifiable ones`() {
        val s = cfg.copy(confirmationPolls = 2)
        val ps = listOf(problem("warn", Severity.WARNING), problem("acked", ack = true), problem("soft", hard = false))
        assertTrue(engine.evaluateHistory(ps, reachable, s).appeared.isEmpty())
        assertEquals(3, engine.evaluateHistory(ps, reachable, s).appeared.size)
        assertTrue(engine.evaluateHistory(ps, reachable, s).appeared.isEmpty())
    }

    @Test fun `history recovery survives notification clear`() {
        val s = cfg.copy(confirmationPolls = 1)
        val p = problem()
        engine.knownProblems[p.key] = KnownProblem("web01 ! disk", "icinga.m1", now - 60)
        poll(p, settings = s); engine.evaluateHistory(listOf(p), reachable, s)
        poll(settings = s); engine.evaluateHistory(emptyList(), reachable, s)
        assertEquals(1, poll(settings = s).cleared.size)
        assertEquals(1, engine.evaluateHistory(emptyList(), reachable, s).recovered.size)
    }

    @Test fun `history ignores absences on unreachable masters`() {
        val s = cfg.copy(confirmationPolls = 1)
        engine.evaluateHistory(listOf(problem()), reachable, s)
        repeat(4) { assertTrue(engine.evaluateHistory(emptyList(), emptySet(), s).recovered.isEmpty()) }
    }
}
