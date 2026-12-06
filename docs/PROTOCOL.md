# Machine output (`--machine`)

`adb-doctor.sh --machine` prints what it finds as events. The plugin's Kotlin engine (`Doctor.kt`) emits the same
events directly, so the two stay comparable. Every meaningful line starts with `@@` and has
tab-separated fields. The plugin ignores any other line, and any `@@` line it does not understand, so an older plugin
keeps working with a newer script.

The parser is `plugin/src/main/kotlin/com/redfox/adbdoctor/engine/DoctorEvent.kt`. **Change both together**, and add a
case to `tests/run.sh` and `DoctorReportTest`.

| Line | Fields | Meaning |
|------|--------|---------|
| `@@step` | `id`, `title` | A check starts. Ids, in order: `adb`, `server`, `devices`, `discovery`, `connect`, `pairing`, `network`, `permission`, `router`, `usb`. These must match `StepCatalog` (a unit test enforces this). |
| `@@log` | `level`, `text` | What the current step found. Levels: `ok`, `fail`, `warn`, `info`, `fixed`, `next` (what the user should do), `detail`. |
| `@@action` | `kind`, `arg` | A fix the UI should offer, because only the user can do it or it needs confirmation (see below). |
| `@@result` | `outcome`, `text` | The last line of `diagnose`. Outcomes: `connected`, `not_connected`, `no_adb`. |
| `@@device` | `serial`, `state`, `transport`, `model` | From `devices`. The state is adb's (`device`, `offline`, `unauthorized`, …); the transport is `wifi` or `usb`. |
| `@@service` | `kind`, `name`, `address`, `connected` | From `devices`. The kind is `connect` or `pairing`; `connected` is `1` when that phone is already an adb device. |
| `@@error` | `text` | `devices` could not ask adb. |

## Actions

| Kind | Arg | The plugin shows |
|------|-----|------------------|
| `pair` | pairing IP:port if the phone is advertising one, else empty | the pairing form, pre-filled |
| `restart` | | Restart adb (asks first) |
| `connect` | IP:port | Connect |
| `manual_connect` | an IP prefix such as `192.168.0.9:`, or empty | Connect by IP… |
| `reconnect` | serial | Fix (runs the doctor with fixes) |
| `usb_to_wifi` | | Switch to Wi-Fi |
| `local_network` | | Open the macOS Local Network settings |
| `firewall_settings` | | Open the firewall settings (macOS Firewall; on Windows, Allow an app through firewall) |
| `network_profile` | | Windows only (plugin): open the network settings to change Public to Private |
| `enable_wireless_debugging` | | instructions for the phone, and Run Again |

## Commands

The plugin used to run these; it now calls the same commands on `Doctor` directly (`diagnose`, `listDevices`,
`connect`, `pair`, `usbToWifi`, `restart`, `disconnect`).

| Command | When |
|---------|------|
| `diagnose --fix --machine` | Run Doctor |
| `diagnose --machine` | Check Only (changes nothing) |
| `devices --machine` | every 4 s while the panel is visible |
| `connect IP:PORT --machine` | Connect, Connect by IP |
| `pair IP:PORT --machine` | pairing form. The code is written to stdin and then wiped. It is never an argument, so it never shows in `ps`. |
| `restart`, `usb-to-wifi`, `disconnect SERIAL` (each with `--machine`) | the matching buttons |

Exit code 0 means success. After a successful fix, the plugin runs the doctor again to confirm the phone connected.
