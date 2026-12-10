# Icinga Monitoring — Android

A native Android client for **Icinga 2**, in the spirit of [Nagstamon](https://nagstamon.de/): it polls one or more Icinga 2 masters over the REST API and raises Android notifications for **new HARD problems**, with anti-flap logic so you are not woken up by blips.

Kotlin · Jetpack Compose · Material 3 · no backend required.

<p align="center">
  <img src="docs/screenshots/monitor.png" width="24%" alt="Monitor">
  <img src="docs/screenshots/detail.png" width="24%" alt="Problem detail">
  <img src="docs/screenshots/events.png" width="24%" alt="Events timeline">
  <img src="docs/screenshots/settings.png" width="24%" alt="Settings">
</p>

> Screenshots use the built-in demo mode — all hosts are fictional (`*.example.com`).

## Features

**Monitoring**
- Multiple Icinga 2 masters polled in parallel via the REST API (`:5665`)
- Hero ring with the count of **HARD CRITICAL / DOWN** problems (green when there are none)
- Per-master health rings, per-severity rings (DOWN / CRIT / WARN / UNKN)
- Filters for master, severity, search, *Unhandled / only Ack-Downtime / All*, HARD only, muted — remembered between launches
- Problem detail sheet: full output, duration, deep link to IcingaWeb2
- Optional actions (ACK, 1h downtime, recheck) when the API user has action permissions
- Pull-to-refresh and a countdown ring until the next poll
- Home-screen widget (critical count per master)

**Notifications**
- Separate Android channels for Critical/Down, Warning, Unknown — each with its own sound/vibration
- Notifications say *what* happened: `🔴 web-03 — http` · first line of the plugin output · `CRITICAL · HARD 3/3 · master`
- Grouped summary when several problems arrive in the same poll
- Persistent status notification that only updates when the state actually changes
- Master-unreachable alert (after 3 failed polls)

**Noise control**
- Only HARD states by default; ignores acknowledged problems and scheduled downtimes
- Minimum HARD duration before alerting (0 / 5 / 10 / 15 min)
- Confirmation over N consecutive polls; ignores objects Icinga marks as *flapping*
- Already-notified problems are persisted — no repeats after restarts
- Quiet hours (Warning/Unknown muted at night, Critical still rings)
- Local mute per problem (1h / 4h / 24h) and optional one-time escalation reminder
- Service exclusion regex (e.g. `smart|throttl|procs`)

**Events timeline** — new problems, recoveries (“recovered after 12′”) and master outages, grouped by day, bursts collapsed.

**Security**
- API credentials stored with `EncryptedSharedPreferences` (Android Keystore)
- TLS certificate pinning (SHA-256 of the master certificate), with a *fetch certificate* helper — works with the Icinga CA without trusting everything
- Optional biometric / device-PIN app lock
- Backups (`Export` / `Import`) never contain credentials in clear text: they are encrypted with a password you choose (PBKDF2-SHA256 → AES-256-GCM) or omitted entirely

## Requirements

- Android 8.0+ (API 26)
- Icinga 2 with the API feature enabled and port `5665` reachable from the phone (VPN / firewall allow-list)
- An API user — read-only is enough, see [`docs/icinga-api-user.conf.example`](docs/icinga-api-user.conf.example)

## Setup

1. Create the API user on every master and reload Icinga 2.
2. Install the APK, open **Settings → Icinga2 Masters**, tap a master and fill in host, port, IcingaWeb2 URL, username and password.
3. Tap **Fetch cert** to pin the master's certificate, then **Test connection**.
4. Pick what should notify you and the poll interval. Exclude the app from battery optimisation on aggressive OEM ROMs so the foreground service keeps running.

## Build

```bash
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

JDK 17 and the Android SDK (compileSdk 34) are required; create `local.properties` with `sdk.dir=/path/to/Android/Sdk` or set `ANDROID_HOME`.

### Demo mode (debug builds only)

```bash
adb shell am start -n io.github.genetzhs.icingamonitor/.MainActivity --ez demo true
```

Serves fictional problems and events without contacting any master — useful for screenshots and UI work.

## Project layout

```
app/src/main/java/io/github/genetzhs/icingamonitor/
├── data/       IcingaApiClient (REST + TLS pinning), MonitorRepository (polling, anti-flap,
│               notifications), SettingsStore, BackupCrypto, DemoData
├── domain/     Models
├── service/    Foreground service, WorkManager worker, notifications, boot receiver
├── ui/         Compose screens: Monitor, Events, Settings + theme
└── widget/     Home-screen widget
docs/           API user example, design preview, screenshots
```

## How polling works

Each poll queries `v1/objects/hosts` (state ≠ UP), `v1/objects/services` (state ≠ OK) and `v1/objects/downtimes` on every master. A problem triggers a notification only when it is HARD, not acknowledged / in downtime, not flapping, older than the minimum duration and seen in the required number of consecutive polls. It is considered recovered after two consecutive successful polls without it, so a master timing out never clears its problems.
