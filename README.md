# adb-doctor

One click to get an Android phone connected over **wireless debugging** (adb over Wi-Fi). It ships as an Android Studio
plugin (**ADB Wi-Fi Doctor**) for macOS, Windows and Linux, and as a terminal script for macOS. Both run the same checks.

When a phone won't connect, press **Run Doctor**. It works through the usual causes in order, fixes what it can, and
when only you can act (pairing, a setting on the phone, an OS permission) it shows a button that does exactly that.

<p>
  <img src="docs/images/needs-you.png" width="380" alt="The doctor found a lost pairing: the Needs you card, the pairing form and the devices list">
  &nbsp;
  <img src="docs/images/connected.png" width="380" alt="Connected over Wi-Fi, with every check passed">
</p>

## Install the plugin

In Android Studio (or any IntelliJ IDE), go to **Settings › Plugins › Marketplace**, search for **ADB Wi-Fi Doctor**,
and install it.

Or install it by hand:

1. Download `adb-wifi-doctor-x.y.z.zip` from the [latest release](https://github.com/Redfox-OSS/adb-doctor/releases),
   or build it yourself (see [Maintaining](docs/MAINTAINING.md)).
2. In Android Studio, go to **Settings › Plugins › ⚙ › Install Plugin from Disk…**, pick the zip, and restart Studio.

It works with Android Studio 2024.3 and newer (and any IntelliJ IDE) on macOS, Windows and Linux.

## Use it

Open **ADB Wi-Fi Doctor** from the right-hand tool window bar (the phone with Wi-Fi waves), or go to
**Tools › ADB Wi-Fi Doctor**.

- **Run Doctor** finds the problem and fixes it. It can restart the adb server and connect phones.
- **Check Only** runs the same checks and changes nothing.
- **Needs you** appears when the doctor can't finish alone. For example, "Pair…" opens a form with the phone's address
  already filled in; you type the 6-digit code from the phone.
- **Devices** lists every phone that is connected (Wi-Fi or USB) and every phone that can be connected. Each row has a
  Connect, Pair, Reconnect, Disconnect or Switch to Wi-Fi button. It refreshes every few seconds.
- The **⋮** menu has the manual tools: Pair with code, Connect by IP (for routers that block discovery), Restart adb
  server, Switch USB phone to Wi-Fi, Local Network settings, and Copy report.

The pairing code is masked, passed to adb once through stdin, and cleared. It is never stored or logged.

## Report a problem

If the doctor can't fix it, click **Report a problem…** (under the buttons, at the bottom of the panel, or in
**Tools › ADB Wi-Fi Doctor**). Describe what happened and it opens your mail app with a report of what each check
found. The report leaves out your user name, home folder, Wi-Fi name and device serial numbers, and the dialog shows
exactly what will be sent before anything leaves your Mac.

<img src="docs/images/report-a-problem.png" width="560" alt="The Report a problem dialog, showing the anonymised report">

## What it checks

1. **adb**: is it installed, recent enough (platform-tools 30+), and is there only one version? Two versions keep
   killing each other's server.
2. **adb server**: does it answer? If it hangs, the doctor restarts it and names whatever holds port 5037.
3. **Known devices**: connected, offline (it reconnects) or unauthorized (accept the prompt on the phone).
4. **Wi-Fi discovery**: `adb mdns`. If adb sees nothing, it asks the OS's Bonjour directly (`dns-sd` on macOS and
   on Windows with Bonjour installed, `avahi-browse` on Linux). If Bonjour sees the phone,
   adb's discovery is stale, so the doctor restarts adb and connects to the address Bonjour resolved.
5. **Connect**: connects every advertised phone. When that fails it probes the port: open means the pairing is lost,
   refused means the port changed, and no reply means the network is dropping traffic.
6. **Pairing**: when the pairing is lost, it asks you to pair, pre-filled from the phone's pairing screen.
7. **Network**: is the phone on your computer's subnet? It also checks ping, a VPN, and the firewall: macOS's
   "Block all incoming connections", a Windows Firewall rule that blocks `adb.exe`, firewalld or ufw on Linux.
8. **Local network access**: on macOS, the Local Network permission (it sends you to the setting; macOS gives no way
   to read it). On Windows, a network set to **Public**, which blocks discovery. Linux has no such setting.
9. **Router**: points you to client isolation.
10. **USB fallback**: `adb tcpip 5555` for a phone on a cable.

## The terminal script (macOS)

```bash
./adb-doctor.sh
```

```bash
./adb-doctor.sh diagnose --fix
```

The first opens the interactive menu, which asks before each fix. The second runs the same checks without a menu and
applies the safe fixes. Other commands:

```text
adb-doctor.sh diagnose          read-only report (exit 0 = connected, 1 = problem, 2 = no adb)
adb-doctor.sh devices           connected phones and phones advertising on Wi-Fi
adb-doctor.sh connect [IP:PORT] connect to the advertised phone, or the given address
adb-doctor.sh pair [IP:PORT]    pair; prompts for the code (hidden)
adb-doctor.sh restart           restart the adb server
adb-doctor.sh usb-to-wifi       switch a USB phone to Wi-Fi on port 5555
adb-doctor.sh disconnect SERIAL
```

Options: `--no-color`, `--yes`, `--machine` (the plugin's format, see [docs/PROTOCOL.md](docs/PROTOCOL.md)). Set
`ADB_PATH` to use a specific adb.

Restarting the adb server drops **every** adb connection on the Mac for a moment. That is why `diagnose` changes
nothing unless you add `--fix`.

## Tips

- Wireless debugging turns itself off when the phone changes Wi-Fi. Toggle it off and on, then run the doctor again.
- Samsung: if USB commands do nothing, turn off **Settings › Security and privacy › Auto Blocker**.

## Contributing

See [docs/MAINTAINING.md](docs/MAINTAINING.md) for the layout, tests, how to add a check, and releases.

## License

GPL-3.0. See [LICENSE](LICENSE).
