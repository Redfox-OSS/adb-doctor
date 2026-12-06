# Changelog

All notable changes to adb-doctor (the script and the ADB Wi-Fi Doctor plugin). The plugin shows the section
for its version under "What's New" in Settings › Plugins.

## [Unreleased]

## [2.1.0] - 2026-12-06

### Added

- **Windows and Linux support** in the plugin. The checks now run inside the plugin, so they work on every OS. On
  Windows they also catch a firewall rule that blocks `adb.exe` and a network set to Public; on Linux, firewalld/ufw
  and Bonjour through `avahi-browse`.

### Changed

- The plugin no longer runs the bundled script. The terminal script stays the macOS command-line tool.

## [2.0.0] - 2026-12-06

### Added

- Side panel on the right with one **Run Doctor** button that diagnoses and fixes, a live checklist of every check,
  and a **Needs you** card for the fixes only you can do.
- **Devices** list: connected phones (Wi-Fi and USB) and phones that can be connected, with Connect, Pair, Reconnect,
  Disconnect and Switch to Wi-Fi buttons. It refreshes every few seconds.
- Pairing form in the panel. The address is filled in from the phone's pairing screen; the code is never stored.
- Connect by IP, for networks that block discovery.
- Script: `--machine` output for the plugin, `devices` and `disconnect` commands, connects every advertised phone,
  names the process holding port 5037 when the server hangs.
- Scenario tests for the script (`tests/run.sh`) and unit tests for the plugin.
- **Report a problem…** in the panel and the Tools menu. It opens your mail app with an anonymised report (no user
  name, Wi-Fi name or device serials) and shows you exactly what it will send first.
- Plugin logo, and the details JetBrains Marketplace needs to list the plugin.

### Changed

- The doctor runs every check even when one phone is already connected, so a second phone is not missed.
- After a pairing, it waits for the phone's connect port instead of asking you for it.
- On Windows and Linux the panel now says it supports macOS only, and that Windows and Linux support is coming soon,
  instead of running checks that can't work there.

### Fixed

- The plugin no longer uses IntelliJ internal APIs, so it passes the Marketplace compatibility check.

## [1.0.0] - 2026-12-06

### Added

- `adb-doctor.sh` troubleshooter with an interactive menu and a read-only `diagnose` mode.
- ADB Wi-Fi Doctor plugin: Tools menu entry and a console tool window with fix buttons.

[Unreleased]: https://github.com/Redfox-OSS/adb-doctor/compare/v2.1.0...HEAD
[2.1.0]: https://github.com/Redfox-OSS/adb-doctor/compare/v2.0.0...v2.1.0
[2.0.0]: https://github.com/Redfox-OSS/adb-doctor/compare/v1.0.0...v2.0.0
[1.0.0]: https://github.com/Redfox-OSS/adb-doctor/tree/v1.0.0
