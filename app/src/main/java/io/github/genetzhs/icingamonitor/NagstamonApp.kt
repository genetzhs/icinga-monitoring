package io.github.genetzhs.icingamonitor

import android.app.Application
import io.github.genetzhs.icingamonitor.data.MonitorRepository
import io.github.genetzhs.icingamonitor.data.SettingsStore

class NagstamonApp : Application() {
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var repository: MonitorRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        repository = MonitorRepository(this, settingsStore)
    }
}
