package io.github.genetzhs.icingamonitor.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.genetzhs.icingamonitor.LocaleHelper
import io.github.genetzhs.icingamonitor.PulseApp
import io.github.genetzhs.icingamonitor.R
import io.github.genetzhs.icingamonitor.domain.PollSnapshot
import io.github.genetzhs.icingamonitor.domain.Severity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile: shows unhandled CRITICAL/DOWN count (or an offline master) and polls on tap.
 * Active (highlighted) while something needs attention.
 */
class StatusTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watchJob: Job? = null

    private val app get() = application as PulseApp

    override fun onStartListening() {
        super.onStartListening()
        watchJob?.cancel()
        watchJob = scope.launch {
            app.repository.snapshot.collect { render(it) }
        }
    }

    override fun onStopListening() {
        watchJob?.cancel()
        watchJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        scope.launch { runCatching { app.repository.pollAll() } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render(snap: PollSnapshot) {
        val tile = qsTile ?: return
        val res = LocaleHelper.localized(this)
        val crit = snap.problems.count {
            it.isHard && !it.isAcknowledged && !it.inDowntime && !it.isUnreachable &&
                (it.severity == Severity.CRITICAL || it.severity == Severity.DOWN)
        }
        val offline = snap.masterStatuses.values.count { !it.isReachable }
        val status = when {
            snap.isPolling -> res.getString(R.string.tile_polling)
            snap.lastPollEpochSec == 0L -> res.getString(R.string.tile_tap_to_check)
            offline > 0 -> res.resources.getQuantityString(R.plurals.tile_masters_offline, offline, offline)
            crit > 0 -> res.resources.getQuantityString(R.plurals.tile_critical, crit, crit)
            else -> res.getString(R.string.tile_all_clear)
        }
        tile.label = res.getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = status
        else tile.label = status
        tile.contentDescription = "${res.getString(R.string.app_name)}: $status"
        tile.state = if (crit > 0 || offline > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
