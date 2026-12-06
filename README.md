# adb-doctor

A one-click troubleshooter for Android **wireless debugging** (adb over Wi-Fi) on macOS. It comes as a shell script and as an Android Studio plugin. Both run the same checks.

It finds where the chain breaks, fixes what it safely can, and tells you the one thing to do next:

| # | Check | What it does |
|---|-------|--------------|
| 1 | adb binary | Finds adb (PATH, `$ANDROID_HOME`, `~/Library/Android/sdk`). Warns if it is older than platform-tools 30, or if several adb versions are installed (they keep killing each other's server). |
| 2 | adb server | Detects a hung server and offers to restart it. |
| 3 | Known devices | Stops here if a Wi-Fi device is already `device`. Handles `offline` (reconnect) and `unauthorized` (accept the prompt or revoke and re-pair). |
| 4 | mDNS discovery | Runs `adb mdns check` and `adb mdns services`. If adb sees nothing, it asks macOS Bonjour (`dns-sd`) directly. If Bonjour sees the phone and adb doesn't, adb's discovery is stale: it restarts the server and connects to the address Bonjour resolved. |
| 5 | Connect | `adb connect` to the advertised port. On failure it probes the port: open means the **pairing is lost**, refused means the port changed, and a timeout means the network is dropping traffic. |
| 6 | Pairing | Walks you through `adb pair`. The pairing IP:port is pre-filled when the phone's pairing dialog is open. The 6-digit code is typed by you, sent to adb on stdin and never stored or logged. |
| 7 | Network | Checks the Mac's Wi-Fi IP and SSID, compares the phone's subnet with the Mac's, pings the phone, and looks for a VPN and the macOS firewall. |
| 8 | Local Network permission | Points you to System Settings › Privacy & Security › Local Network. macOS gives scripts no way to read this setting. |
| 9 | Router | Points you to client (AP) isolation. |
| 10 | USB fallback | `adb tcpip 5555` and `adb connect` for a phone on a cable. |

## Script

```bash
chmod +x adb-doctor.sh
```

```bash
./adb-doctor.sh
```

With no arguments you get the interactive menu, which asks before each fix. Other commands:

```text
adb-doctor.sh diagnose          read-only report; changes nothing (exit 0 = connected, 1 = problem, 2 = no adb)
adb-doctor.sh diagnose --fix    same, and applies safe fixes (restart adb server, adb connect)
adb-doctor.sh restart           adb kill-server + start-server
adb-doctor.sh connect [IP:PORT] connect to the advertised device or the given address
adb-doctor.sh pair [IP:PORT]    pair; prompts for the code (hidden input)
adb-doctor.sh usb-to-wifi       switch a USB-connected phone to Wi-Fi on port 5555
adb-doctor.sh services          list what adb's mDNS sees (tab-separated)
```

Options: `--no-color`, `--yes` (accept every fix in the menu). Set `ADB_PATH=/path/to/adb` to choose a specific adb.

To have it on your PATH:

```bash
ln -s "$PWD/adb-doctor.sh" /usr/local/bin/adb-doctor
```

Restarting the adb server drops **every** adb connection on the Mac for a moment, including running debug sessions and installs. That is why `diagnose` is read-only unless you add `--fix`.

## Android Studio plugin

The plugin is in `plugin/`. It ships `adb-doctor.sh` inside the jar, so the IDE and the terminal always run the same checks.

### Install

1. Build the zip (or download it from a GitHub release):

   ```bash
   cd plugin && JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew buildPlugin
   ```

   The zip is written to `plugin/build/distributions/adb-wifi-doctor-1.0.0.zip`.
2. In Android Studio, go to **Settings › Plugins › ⚙ › Install Plugin from Disk…**, pick the zip, and restart when it asks.

The build compiles against your local Android Studio install (`~/Applications/Android Studio.app` by default; pass `-PideLocalPath=...` for another location), so nothing large is downloaded. Use Studio's own JBR as `JAVA_HOME`, because recent Studio builds need Java 25 to compile against. The plugin targets build 243 (2024.3) and newer.

### Use

- **Tools › ADB Wi-Fi Doctor › Diagnose**: opens the tool window and runs the read-only check.
- The **ADB Wi-Fi Doctor** tool window (bottom right) has these buttons:
  - **Diagnose**: read-only check.
  - **Diagnose and Fix**: the check, plus the safe fixes.
  - **Restart adb Server**: asks first, because it drops all adb connections.
  - **Connect…**: pre-filled with the advertised address.
  - **Pair with Code…**: the IP:port is pre-filled when the phone's pairing dialog is open. The code field is masked and cleared after use.
  - **USB to Wi-Fi**: `adb tcpip 5555` and connect for a phone on a cable.
  - **Open Local Network Settings**.

To try changes without touching your installed Studio, run `./gradlew runIde`. It opens a sandboxed Studio on this folder.

## The usual failure, step by step

1. The phone disappears from Studio, and `adb devices` and `adb mdns services` are both empty. adb's discovery has gone stale: **Diagnose and Fix** restarts the server.
2. The phone shows up in mDNS, but `adb connect` says "failed to connect", while the port answers. The pairing was lost.
3. On the phone, go to **Wireless debugging › Pair device with pairing code**. Then use **Pair with Code…** and type the 6 digits. The doctor pairs and then connects.

Samsung: if USB commands do nothing, turn off **Settings › Security and privacy › Auto Blocker**.

## License

GPL-3.0. See [LICENSE](LICENSE).
