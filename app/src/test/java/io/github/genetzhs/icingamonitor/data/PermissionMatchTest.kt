package io.github.genetzhs.icingamonitor.data

import io.github.genetzhs.icingamonitor.data.IcingaApiClient.Companion.permissionMatches
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionMatchTest {
    private val ack = "actions/acknowledge-problem"

    @Test fun `wildcards grant acknowledge`() {
        assertTrue(permissionMatches("*", ack))
        assertTrue(permissionMatches("actions/*", ack))
        assertTrue(permissionMatches(ack, ack))
    }

    @Test fun `read-only permissions do not`() {
        assertFalse(permissionMatches("objects/query/*", ack))
        assertFalse(permissionMatches("status/query", ack))
        assertFalse(permissionMatches("actions/reschedule-check", ack))
    }
}
