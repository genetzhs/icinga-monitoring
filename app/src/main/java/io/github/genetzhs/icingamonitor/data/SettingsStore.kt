package io.github.genetzhs.icingamonitor.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import io.github.genetzhs.icingamonitor.domain.AlertSettings
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SettingsStore(context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("nagstamon_prefs", Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "nagstamon_secure_creds",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            context.getSharedPreferences("nagstamon_creds_fallback", Context.MODE_PRIVATE)
        }
    }

    private val _masters = MutableStateFlow(loadMasters())
    val masters: StateFlow<List<MasterConfig>> = _masters.asStateFlow()

    private val _settings = MutableStateFlow(loadAlertSettings())
    val settings: StateFlow<AlertSettings> = _settings.asStateFlow()

    private val _mutedKeys = MutableStateFlow(loadMutedKeys())
    val mutedKeys: StateFlow<Map<String, Long>> = _mutedKeys.asStateFlow()

    private val _events = MutableStateFlow(loadEvents())
    val events: StateFlow<List<io.github.genetzhs.icingamonitor.domain.AlertEvent>> = _events.asStateFlow()

    private fun loadMutedKeys(): Map<String, Long> {
        val raw = prefs.getString(KEY_MUTED_KEYS, null) ?: return emptyMap()
        val now = System.currentTimeMillis() / 1000L
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }
            .getOrDefault(emptyMap())
            .filterValues { it > now }
    }

    fun muteKey(key: String, durationHours: Int) {
        val expires = (System.currentTimeMillis() / 1000L) + durationHours * 3600L
        val next = _mutedKeys.value.toMutableMap().apply { put(key, expires) }
        _mutedKeys.value = next
        prefs.edit().putString(KEY_MUTED_KEYS, json.encodeToString(next)).apply()
    }

    fun unmuteKey(key: String) {
        val next = _mutedKeys.value.toMutableMap().apply { remove(key) }
        _mutedKeys.value = next
        prefs.edit().putString(KEY_MUTED_KEYS, json.encodeToString(next)).apply()
    }

    private fun loadEvents(): List<io.github.genetzhs.icingamonitor.domain.AlertEvent> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<io.github.genetzhs.icingamonitor.domain.AlertEvent>>(raw)
        }.getOrDefault(emptyList())
    }

    fun appendEvents(newEvents: List<io.github.genetzhs.icingamonitor.domain.AlertEvent>) {
        if (newEvents.isEmpty()) return
        val combined = (newEvents + _events.value).take(120)
        _events.value = combined
        prefs.edit().putString(KEY_EVENTS, json.encodeToString(combined)).apply()
    }

    fun clearEvents() {
        _events.value = emptyList()
        prefs.edit().remove(KEY_EVENTS).apply()
    }

    /** Credentials are never written in plain text: encrypted with [password], or left out when it is blank. */
    fun exportBackupJson(password: String): String {
        val creds = _masters.value.associate { it.id to getCredentials(it.id) }
        val encrypted = if (password.isNotEmpty()) {
            BackupCrypto.encrypt(json.encodeToString(creds), password)
        } else null
        val bundle = io.github.genetzhs.icingamonitor.domain.BackupBundle(
            masters = _masters.value,
            settings = _settings.value,
            credentials = emptyMap(),
            encryptedCredentials = encrypted
        )
        return json.encodeToString(bundle)
    }

    fun backupNeedsPassword(rawJson: String): Boolean = runCatching {
        json.decodeFromString<io.github.genetzhs.icingamonitor.domain.BackupBundle>(rawJson).encryptedCredentials != null
    }.getOrDefault(false)

    fun importBackupJson(rawJson: String, password: String = ""): Result<Unit> = runCatching {
        val bundle = json.decodeFromString<io.github.genetzhs.icingamonitor.domain.BackupBundle>(rawJson)
        val creds: Map<String, MasterCredentials> = when {
            bundle.encryptedCredentials != null -> {
                val plain = runCatching { BackupCrypto.decrypt(bundle.encryptedCredentials, password) }
                    .getOrElse { throw IllegalArgumentException("Λάθος κωδικός backup") }
                json.decodeFromString(plain)
            }
            else -> bundle.credentials // legacy v1 files
        }
        if (bundle.masters.isNotEmpty()) {
            _masters.value = bundle.masters
            prefs.edit().putString(KEY_MASTERS, json.encodeToString(bundle.masters)).apply()
        }
        updateAlertSettings(bundle.settings)
        creds.forEach { (id, c) ->
            if (c.username.isNotBlank() && c.password.isNotBlank()) saveCredentials(id, c)
        }
    }

    fun loadAlertedKeys(): Set<String> =
        prefs.getStringSet(KEY_ALERTED_KEYS, emptySet())?.toSet() ?: emptySet()

    fun saveAlertedKeys(keys: Set<String>) {
        prefs.edit().putStringSet(KEY_ALERTED_KEYS, keys.toSet()).apply()
    }

    fun loadAlertState(): io.github.genetzhs.icingamonitor.domain.AlertState {
        val raw = prefs.getString(KEY_ALERT_STATE, null)
            ?: return io.github.genetzhs.icingamonitor.domain.AlertState()
        return runCatching {
            json.decodeFromString<io.github.genetzhs.icingamonitor.domain.AlertState>(raw)
        }.getOrDefault(io.github.genetzhs.icingamonitor.domain.AlertState())
    }

    fun saveAlertState(state: io.github.genetzhs.icingamonitor.domain.AlertState) {
        prefs.edit().putString(KEY_ALERT_STATE, json.encodeToString(state)).apply()
    }

    fun hasBaselineSaved(): Boolean = prefs.getBoolean(KEY_HAS_BASELINE, false)

    fun markBaselineSaved() {
        prefs.edit().putBoolean(KEY_HAS_BASELINE, true).apply()
    }

    init {
        importProvisionFileIfPresent(context)
    }

    /**
     * One-shot provisioning (adb / MDM): a backup bundle (plain or encrypted-less v1/v2 JSON)
     * dropped at files/provision.json is imported on first start and deleted immediately.
     */
    private fun importProvisionFileIfPresent(context: Context) {
        val f = java.io.File(context.filesDir, "provision.json")
        if (!f.exists()) return
        runCatching { importBackupJson(f.readText()) }
        f.delete()
    }

    private fun loadMasters(): List<MasterConfig> {
        val raw = prefs.getString(KEY_MASTERS, null)
        if (raw.isNullOrBlank()) return defaultMasters()
        return runCatching { json.decodeFromString<List<MasterConfig>>(raw) }
            .getOrElse { defaultMasters() }
    }

    private fun loadAlertSettings(): AlertSettings {
        val raw = prefs.getString(KEY_ALERT_SETTINGS, null) ?: return AlertSettings()
        return runCatching { json.decodeFromString<AlertSettings>(raw) }
            .getOrElse { AlertSettings() }
    }

    fun updateMaster(updated: MasterConfig) {
        val list = _masters.value.map { if (it.id == updated.id) updated else it }
        _masters.value = list
        prefs.edit().putString(KEY_MASTERS, json.encodeToString(list)).apply()
    }

    fun updateAlertSettings(updated: AlertSettings) {
        _settings.value = updated
        prefs.edit().putString(KEY_ALERT_SETTINGS, json.encodeToString(updated)).apply()
    }

    fun getCredentials(masterId: String): MasterCredentials {
        val u = securePrefs.getString("user_$masterId", "") ?: ""
        val p = securePrefs.getString("pass_$masterId", "") ?: ""
        return MasterCredentials(username = u, password = p)
    }

    fun saveCredentials(masterId: String, creds: MasterCredentials) {
        securePrefs.edit()
            .putString("user_$masterId", creds.username.trim())
            .putString("pass_$masterId", creds.password)
            .apply()
    }

    companion object {
        private const val KEY_MASTERS = "masters_json"
        private const val KEY_ALERT_SETTINGS = "alert_settings_json"
        private const val KEY_ALERTED_KEYS = "alerted_keys_set"
        private const val KEY_HAS_BASELINE = "has_baseline_bool"
        private const val KEY_MUTED_KEYS = "muted_keys_json"
        private const val KEY_EVENTS = "events_json"
        private const val KEY_ALERT_STATE = "alert_state_json"

        /** Placeholders only — real masters are configured in the app (Settings → master) or restored from a backup. */
        fun defaultMasters(): List<MasterConfig> = listOf(
            MasterConfig(
                id = "master1",
                name = "icinga-master-1.example.com",
                host = "icinga-master-1.example.com",
                apiPort = 5665,
                webUrl = "https://icinga-master-1.example.com/icingaweb2",
                versionHint = "Icinga2"
            ),
            MasterConfig(
                id = "master2",
                name = "icinga-master-2.example.com",
                host = "icinga-master-2.example.com",
                apiPort = 5665,
                webUrl = "https://icinga-master-2.example.com/icingaweb2",
                versionHint = "Icinga2"
            )
        )
    }
}
