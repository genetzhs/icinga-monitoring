package io.github.genetzhs.icingamonitor.data

import io.github.genetzhs.icingamonitor.domain.AlertEvent
import io.github.genetzhs.icingamonitor.domain.EventType
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterStatus
import io.github.genetzhs.icingamonitor.domain.PollSnapshot
import io.github.genetzhs.icingamonitor.domain.Severity

/** Fictional data for screenshots / UI development (debug builds, `--ez demo true`). */
object DemoData {

    fun snapshot(masters: List<MasterConfig>): PollSnapshot {
        val now = System.currentTimeMillis() / 1000L
        val m1 = masters.getOrNull(0)
        val m2 = masters.getOrNull(1) ?: m1
        fun p(
            m: MasterConfig?, host: String, svc: String, sev: Severity, ageMin: Long, out: String,
            hard: Boolean = true, ack: Boolean = false
        ) = IcingaProblem(
            key = "${m?.id}|$host!$svc",
            masterId = m?.id ?: "master1",
            masterHost = m?.host ?: "icinga-master.example.com",
            masterWebUrl = m?.webUrl ?: "",
            hostName = host,
            serviceName = if (sev == Severity.DOWN) "Host Check" else svc,
            isHostProblem = sev == Severity.DOWN,
            severity = sev,
            isHard = hard,
            attempt = if (hard) 3 else 1,
            maxAttempts = 3,
            isAcknowledged = ack,
            inDowntime = false,
            output = out,
            lastCheckEpochSec = now - 40,
            lastStateChangeEpochSec = now - ageMin * 60
        )

        val problems = listOf(
            p(m2, "edge-02.example.net", "host", Severity.DOWN, 18, "PING CRITICAL - Packet loss = 100%"),
            p(m1, "db-01.example.com", "mysql-replication", Severity.CRITICAL, 42, "CRITICAL - Slave IO thread not running, lag 1840s"),
            p(m1, "web-03.example.com", "http", Severity.CRITICAL, 7, "HTTP CRITICAL: HTTP/1.1 502 Bad Gateway - 0.412 second response time"),
            p(m1, "mail-01.example.com", "mailqueue", Severity.WARNING, 95, "WARNING - 284 mails in queue (warn 200, crit 500)"),
            p(m2, "app-07.example.net", "disk /", Severity.WARNING, 60 * 27, "DISK WARNING - free space: / 9 GB (13.7% inode=84%)"),
            p(m2, "app-11.example.net", "load", Severity.WARNING, 12, "WARNING - load average: 7.69, 6.27, 5.76"),
            p(m1, "backup-01.example.com", "backup-age", Severity.WARNING, 60 * 6, "WARNING - last backup 26h ago", ack = true),
            p(m2, "cache-02.example.net", "redis", Severity.UNKNOWN, 25, "UNKNOWN - NRPE: Command timed out after 30 seconds")
        )
        val statuses = listOfNotNull(m1, m2).distinct().mapIndexed { i, m ->
            m.id to MasterStatus(m.id, m.host, isReachable = true, latencyMs = if (i == 0) 184 else 312, lastSuccessEpochSec = now)
        }.toMap()
        return PollSnapshot(problems = problems, masterStatuses = statuses, lastPollEpochSec = now, isPolling = false)
    }

    fun events(masters: List<MasterConfig>): List<AlertEvent> {
        val now = System.currentTimeMillis() / 1000L
        val h1 = masters.getOrNull(0)?.host ?: "icinga-master-1.example.com"
        val h2 = masters.getOrNull(1)?.host ?: h1
        var n = 0
        fun e(ago: Long, type: EventType, title: String, sub: String, host: String, sev: String) =
            AlertEvent("demo_${n++}", now - ago, type, title, sub, host, sev)
        return listOf(
            e(60 * 7, EventType.NEW, "web-03.example.com ! http", "HTTP CRITICAL: 502 Bad Gateway", h1, "CRITICAL"),
            e(60 * 18, EventType.NEW, "edge-02.example.net ! host-down", "PING CRITICAL - Packet loss = 100%", h2, "CRITICAL"),
            e(60 * 31, EventType.CLEARED, "api-02.example.net ! ping4", "Recovered", h2, "OK"),
            e(60 * 31 + 5, EventType.CLEARED, "api-04.example.net ! ping4", "Recovered", h2, "OK"),
            e(60 * 31 + 9, EventType.CLEARED, "api-05.example.net ! ping4", "Recovered", h2, "OK"),
            e(60 * 38, EventType.NEW, "api-02.example.net ! ping4", "PING CRITICAL - Packet loss = 100%", h2, "CRITICAL"),
            e(60 * 42, EventType.NEW, "db-01.example.com ! mysql-replication", "Slave IO thread not running", h1, "CRITICAL"),
            e(60 * 75, EventType.MASTER_UP, h2, "Master connectivity restored (312ms)", h2, "OK"),
            e(60 * 81, EventType.MASTER_DOWN, h2, "timeout", h2, "DOWN"),
            e(60 * 60 * 26, EventType.CLEARED, "web-01.example.com ! ssl-cert", "Recovered", h1, "OK"),
            e(60 * 60 * 29, EventType.NEW, "web-01.example.com ! ssl-cert", "SSL CRITICAL - certificate expires in 3 days", h1, "CRITICAL")
        )
    }
}
