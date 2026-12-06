package com.redfox.adbdoctor.engine

import com.redfox.adbdoctor.engine.DoctorEvent.ActionKind
import com.redfox.adbdoctor.engine.DoctorEvent.Level
import com.redfox.adbdoctor.engine.DoctorEvent.Outcome
import java.io.File

/** Turns the doctor's findings into [DoctorEvent]s, the same events adb-doctor.sh prints with --machine. */
class Reporter(private val sink: (DoctorEvent) -> Unit) {
    fun step(id: String, title: String) = sink(DoctorEvent.Step(id, title))
    fun log(level: Level, text: String) = sink(DoctorEvent.Log(level, text.replace(Regex("[\\t\\r\\n]+"), " ").trim()))
    fun ok(text: String) = log(Level.OK, text)
    fun bad(text: String) = log(Level.FAIL, text)
    fun warn(text: String) = log(Level.WARN, text)
    fun info(text: String) = log(Level.INFO, text)
    fun fixed(text: String) = log(Level.FIXED, text)
    fun next(text: String) = log(Level.NEXT, text)
    fun details(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { log(Level.DETAIL, it) }
    fun action(kind: ActionKind, arg: String = "") = sink(DoctorEvent.Action(kind, arg))
    fun result(outcome: Outcome, text: String) = sink(DoctorEvent.Result(outcome, text))
    fun emit(event: DoctorEvent) = sink(event)
}

/** Test hooks, also used by `runIde -PfakeAdb` demos. Same variables as the script. */
data class Overrides(
    val bonjour: List<String>? = null,
    val resolve: String? = null,
    val probe: String? = null,
    val waitMs: Long? = null,
) {
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()) = Overrides(
            bonjour = env["ADB_DOCTOR_TEST_BONJOUR"]?.lines()?.filter { it.isNotBlank() },
            resolve = env["ADB_DOCTOR_TEST_RESOLVE"],
            probe = env["ADB_DOCTOR_TEST_PROBE"]?.takeIf { it.isNotBlank() },
            waitMs = env["ADB_DOCTOR_TEST_WAIT"]?.toDoubleOrNull()?.let { (it * 1000).toLong() },
        )
    }
}

/**
 * The checks, ported from adb-doctor.sh so they run on macOS, Windows and Linux. Keep the order and the
 * wording in step with the script (see docs/MAINTAINING.md).
 *
 * [fix] lets it restart the adb server and connect; without it nothing changes.
 */
class Doctor(
    private val host: HostOs,
    private val r: Reporter,
    private val fix: Boolean = false,
    private val findAdb: () -> Adb? = { AdbProcess.find(host) },
    private val overrides: Overrides = Overrides.fromEnv(),
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val adbTimeout: Long = 10,
) {
    private data class Svc(val name: String, val address: String)
    private data class Dev(val serial: String, val state: String, val model: String)

    private lateinit var adb: Adb
    private var serverRestarted = false
    private var connectServices = listOf<Svc>()
    private var pairingServices = listOf<Svc>()
    private var wifiDevices = listOf<Dev>()
    private var usbDevices = listOf<Dev>()
    private var needsPairing = false
    private var pairHint = ""
    private var connectFailed = false
    private val pc get() = host.computer

    // ---------- commands ----------

    /** Every check in order. Returns 0 when a phone is connected over Wi-Fi, 1 for a problem, 2 when adb is missing. */
    fun diagnose(): Int {
        when (checkAdb()) {
            2 -> { r.result(Outcome.NO_ADB, "adb is not installed"); return 2 }
            1 -> { r.result(Outcome.NOT_CONNECTED, "adb is too old"); return 1 }
        }
        if (!checkServer()) { r.result(Outcome.NOT_CONNECTED, "The adb server is not responding"); return 1 }
        checkExistingDevices()
        val discovered = checkMdns()
        if (discovered) checkConnect()
        checkPairing()
        refreshDevices()
        if (wifiConnected() && !needsPairing && !connectFailed) {
            val names = wifiDevices.filter { it.state == "device" }.mapNotNull { it.model.ifBlank { null } }.joinToString()
            r.result(Outcome.CONNECTED, "Connected over Wi-Fi${if (names.isNotEmpty()) ": $names" else ""}. Android Studio lists it in the device picker.")
            return 0
        }
        checkNetwork()
        checkPermission()
        checkRouter()
        checkUsb()
        if (wifiConnected()) {
            r.result(Outcome.CONNECTED, "A device is connected over Wi-Fi, but another needs attention (see above).")
            return 0
        }
        r.result(
            Outcome.NOT_CONNECTED,
            when {
                needsPairing -> "Pair this $pc with the phone again."
                !discovered -> "No phone is advertising wireless debugging on this network."
                else -> "The phone was found but could not be connected."
            },
        )
        return 1
    }

    /** Connected devices plus every phone advertising on Wi-Fi, as Device and Service events. */
    fun listDevices(): Boolean {
        if (!useAdb()) { r.emit(DoctorEvent.Error("adb is not installed")); return false }
        if (!refreshDevices()) { r.emit(DoctorEvent.Error("adb server not responding")); return false }
        refreshServices()
        (wifiDevices + usbDevices).forEach { d ->
            val transport = if (d in wifiDevices) DoctorEvent.Transport.WIFI else DoctorEvent.Transport.USB
            r.emit(DoctorEvent.Device(d.serial, d.state, transport, d.model))
        }
        connectServices.forEach { r.emit(DoctorEvent.Service(DoctorEvent.ServiceKind.CONNECT, it.name, it.address, serviceConnected(it))) }
        pairingServices.forEach { r.emit(DoctorEvent.Service(DoctorEvent.ServiceKind.PAIRING, it.name, it.address, false)) }
        return true
    }

    fun restart(): Boolean = useAdbOrFail() && doRestart()

    fun connect(target: String): Boolean {
        if (!useAdbOrFail()) return false
        val address = target.ifBlank { refreshServices(); connectServices.firstOrNull()?.address.orEmpty() }
        if (!validHostPort(address)) { r.bad("No advertised device; pass IP:port"); return false }
        return when (doConnect(address)) {
            ConnectResult.OK -> true
            ConnectResult.REFUSED -> { explainConnectFailure(address); false }
            ConnectResult.OTHER -> false
        }
    }

    /** Pairs with [target] using [code]. The code is passed to adb once through stdin and wiped. */
    fun pair(target: String, code: CharArray): Boolean {
        if (!useAdbOrFail()) return false
        return doPair(target, code)
    }

    fun usbToWifi(): Boolean = useAdbOrFail() && doUsbToWifi()

    fun disconnect(serial: String): Boolean {
        if (!useAdbOrFail()) return false
        if (serial.isBlank()) { r.bad("Pass the device serial"); return false }
        r.details(adb.run("disconnect", serial, timeoutSeconds = adbTimeout).text)
        r.ok("Disconnected $serial")
        return true
    }

    // ---------- adb ----------

    private fun useAdb(): Boolean {
        if (::adb.isInitialized) return true
        adb = findAdb() ?: return false
        return true
    }

    private fun useAdbOrFail(): Boolean = useAdb().also { if (!it) r.bad("adb not found. ${installHint()}") }

    private fun adbQ(vararg args: String, timeout: Long = adbTimeout) = adb.run(*args, timeoutSeconds = timeout)

    private fun refreshDevices(): Boolean {
        val out = adbQ("devices", "-l")
        if (out.timedOut || !out.text.contains("List of devices")) return false
        val rows = out.text.lines().dropWhile { !it.startsWith("List of devices") }.drop(1)
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("*") }
            .map { line ->
                val f = line.split(Regex("\\s+"))
                Dev(f[0], f.getOrElse(1) { "" }, Regex("model:(\\S+)").find(line)?.groupValues?.get(1)?.replace('_', ' ').orEmpty())
            }
        wifiDevices = rows.filter { isNetworkSerial(it.serial) }
        usbDevices = rows.filterNot { isNetworkSerial(it.serial) }
        return true
    }

    private fun refreshServices() {
        val rows = adbQ("mdns", "services").text.lines().map { it.trim().split(Regex("\\s+")) }.filter { it.size >= 3 }
        connectServices = rows.filter { "_adb-tls-connect" in it[1] }.map { Svc(it[0], it[2]) }
        pairingServices = rows.filter { "_adb-tls-pairing" in it[1] }.map { Svc(it[0], it[2]) }
    }

    private fun wifiConnected() = wifiDevices.any { it.state == "device" }

    private fun serviceConnected(s: Svc) =
        wifiDevices.any { it.state == "device" && (it.serial.startsWith("${s.name}.") || it.serial == s.address) }

    private fun awaitServices(): Boolean {
        repeat(4) {
            refreshServices()
            if (connectServices.isNotEmpty()) return true
            sleep(overrides.waitMs ?: 2_000)
        }
        return false
    }

    private fun probe(ip: String, port: Int) = overrides.probe ?: Net.probe(ip, port)
    private fun bonjourSees(type: String) = overrides.bonjour ?: host.bonjourBrowse(type, 3.0)
    private fun bonjourResolve(name: String, type: String) = overrides.resolve?.ifBlank { null } ?: host.bonjourResolve(name, type)

    // ---------- actions ----------

    private fun doRestart(): Boolean {
        r.info("Restarting the adb server (this drops every adb connection on this $pc for a moment)")
        adbQ("kill-server")
        sleep(1_000)
        val out = adbQ("start-server", timeout = 20)
        r.details(out.text)
        if (out.exitCode == 0) {
            serverRestarted = true
            r.fixed("adb server restarted")
            return true
        }
        r.bad("adb server did not start")
        return false
    }

    private enum class ConnectResult { OK, REFUSED, OTHER }

    private fun doConnect(target: String): ConnectResult {
        r.info("adb connect $target")
        val out = adbQ("connect", target, timeout = 15).text
        r.details(out)
        if (Regex("^(connected to|already connected)", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).containsMatchIn(out)) {
            sleep(1_000)
            refreshDevices()
            if (wifiConnected()) { r.fixed("Connected to $target"); return ConnectResult.OK }
            r.warn("adb says connected, but the device is not ready yet (offline or unauthorized)")
            return ConnectResult.OTHER
        }
        if (Regex("failed to connect|refused|cannot connect|failed to authenticate", RegexOption.IGNORE_CASE).containsMatchIn(out)) return ConnectResult.REFUSED
        return ConnectResult.OTHER
    }

    private fun explainConnectFailure(target: String) {
        val ip = target.substringBeforeLast(':')
        when (probe(ip, target.substringAfterLast(':').toIntOrNull() ?: 0)) {
            "open" -> {
                r.bad("$target answers, but refused this $pc: the pairing is lost (or was never made)")
                r.next("Pair again: on the phone open Wireless debugging > Pair device with pairing code.")
                needsPairing = true; pairHint = ip
            }
            "refused" -> {
                r.bad("$target refused the connection: the port changed (wireless debugging was toggled or the phone rebooted)")
                r.next("Restart the adb server to refresh the advertised port, or connect to the IP:port on the Wireless debugging screen.")
                r.action(ActionKind.RESTART); r.action(ActionKind.MANUAL_CONNECT, "$ip:")
            }
            else -> {
                r.bad("No reply from $target: something between the $pc and the phone drops the traffic")
                r.next("See the network checks below (subnet, VPN, firewall, router client isolation).")
            }
        }
        connectFailed = true
    }

    private fun doPair(target: String, code: CharArray): Boolean {
        var address = target
        if (address.isBlank()) {
            refreshServices()
            address = pairingServices.firstOrNull()?.address.orEmpty()
            if (address.isNotEmpty()) r.info("Phone is advertising a pairing service at $address")
        }
        val digits = code.filter { it.isDigit() }.toCharArray()
        try {
            if (!validHostPort(address)) { r.bad("Need the pairing address as IP:port (e.g. 192.168.0.9:37123)"); return false }
            if (digits.size != 6) { r.bad("The pairing code must be 6 digits"); return false }
            r.info("adb pair $address")
            val out = adb.run("pair", address, timeoutSeconds = 20, stdin = digits).text
            r.details(out.replace("Enter pairing code: ", ""))
            if (out.contains("successfully paired", ignoreCase = true)) {
                r.fixed("Paired with $address")
                // The phone advertises its connect port after pairing; adb usually auto-connects within seconds.
                val ip = address.substringBeforeLast(':')
                for (attempt in 1..5) {
                    sleep(2_000)
                    refreshDevices()
                    if (wifiConnected()) { r.ok("Device connected"); return true }
                    refreshServices()
                    val c = connectServices.firstOrNull { it.address.startsWith("$ip:") }?.address
                    if (c != null) {
                        if (doConnect(c) == ConnectResult.OK) return true
                        break
                    }
                }
                r.next("Paired. Now connect to the IP:port on the Wireless debugging screen (not the pairing port).")
                r.action(ActionKind.MANUAL_CONNECT, "$ip:")
                return true
            }
            if (Regex("wrong password|failed", RegexOption.IGNORE_CASE).containsMatchIn(out)) {
                r.bad("Pairing failed: wrong or expired code. The code changes each time the pairing dialog opens.")
            } else {
                r.bad("Pairing failed. Keep the phone's pairing dialog open and try again with the code it shows.")
            }
            return false
        } finally {
            digits.fill('0')
        }
    }

    private fun doUsbToWifi(): Boolean {
        refreshDevices()
        val serial = usbDevices.firstOrNull { it.state == "device" }?.serial
        if (serial == null) {
            r.bad("No authorised USB device. Plug the phone in with a data cable and accept the 'Allow USB debugging' prompt.")
            r.next("Samsung: if nothing shows up, turn off Settings > Security and privacy > Auto Blocker (it blocks USB commands).")
            return false
        }
        val ip = Regex("inet ([0-9.]+)/").find(adbQ("-s", serial, "shell", "ip", "-f", "inet", "addr", "show", "wlan0").text)?.groupValues?.get(1)
        if (ip == null) { r.bad("Could not read the phone's Wi-Fi IP. Is the phone on Wi-Fi?"); return false }
        r.info("Phone $serial is at $ip; switching adb to TCP port $TCP_PORT")
        r.details(adbQ("-s", serial, "tcpip", "$TCP_PORT").text)
        sleep(2_000)
        if (doConnect("$ip:$TCP_PORT") == ConnectResult.OK) {
            r.next("You can unplug the cable. This lasts until the phone reboots.")
            return true
        }
        r.bad("Could not connect over Wi-Fi even after adb tcpip. The network is blocking it (see the network checks).")
        return false
    }

    // ---------- checks ----------

    private fun checkAdb(): Int {
        r.step("adb", "adb binary")
        if (!useAdb()) {
            r.bad("adb not found on PATH or in the Android SDK")
            r.next(installHint())
            return 2
        }
        val version = adbQ("version").text
        val mine = Regex("^Version (\\S+)", RegexOption.MULTILINE).find(version)?.groupValues?.get(1).orEmpty()
        r.ok("Using ${adb.path} (${version.lines().getOrNull(1)?.trim().orEmpty()})")
        val major = mine.substringBefore('.').toIntOrNull()
        if (major == null || major < MIN_ADB_MAJOR) {
            r.bad("adb is too old for Wi-Fi pairing (need platform-tools $MIN_ADB_MAJOR+)")
            r.next("Update Platform Tools from the SDK Manager")
            return 1
        }
        // Two different adb versions fighting over port 5037 keep killing each other's server.
        val others = AdbProcess.candidates(host, System.getenv())
            .filter { it.isFile && it.canExecute() }
            .map { it.canonicalFile }.distinct()
            .filter { it != File(adb.path).canonicalFile }
            .mapNotNull { other ->
                val v = Regex("^Version (\\S+)", RegexOption.MULTILINE).find(Shell.run(listOf(other.path, "version"), 5).text)?.groupValues?.get(1)
                if (v != null && v != mine) "${other.path} ($v)" else null
            }
        if (others.isNotEmpty()) {
            r.warn("Other adb versions installed: ${others.joinToString()}")
            r.next("Mixed versions restart each other's server and drop devices. Keep one (Android Studio's) and remove the rest.")
        }
        return 0
    }

    private fun checkServer(): Boolean {
        r.step("server", "adb server")
        if (refreshDevices()) { r.ok("adb server is responding"); return true }
        r.bad("adb server did not answer within $adbTimeout s (stale or wedged)")
        host.portHolder(5037)?.let { r.info("Port 5037 is held by: $it") }
        if (fix && doRestart() && refreshDevices()) return true
        r.next("Restart the adb server (adb kill-server && adb start-server).")
        r.action(ActionKind.RESTART)
        return false
    }

    private fun checkExistingDevices(): Boolean {
        r.step("devices", "Devices adb already knows")
        if (wifiDevices.isEmpty() && usbDevices.isEmpty()) { r.info("No devices attached"); return false }
        for (d in wifiDevices) {
            val name = d.model.ifBlank { d.serial }
            when (d.state) {
                "device" -> r.ok("Connected over Wi-Fi: $name")
                "offline" -> {
                    r.warn("Offline over Wi-Fi: $name (a stale connection after the phone slept or changed network)")
                    if (fix) {
                        r.details(adbQ("disconnect", d.serial).text)
                        sleep(1_000)
                        refreshServices()
                        connectServices.firstOrNull()?.let { doConnect(it.address) }
                    } else {
                        r.next("Disconnect it (adb disconnect ${d.serial}) and connect again.")
                        r.action(ActionKind.RECONNECT, d.serial)
                    }
                }
                "unauthorized" -> {
                    r.bad("Unauthorized over Wi-Fi: ${d.serial}")
                    r.next("Unlock the phone and accept the 'Allow wireless debugging' prompt. If none appears: Developer options > Revoke USB debugging authorisations, then pair again.")
                    r.action(ActionKind.PAIR)
                }
                else -> r.warn("Wi-Fi device in state '${d.state}': ${d.serial}")
            }
        }
        if (usbDevices.isNotEmpty()) {
            r.info("USB device(s) attached:")
            usbDevices.forEach { r.log(Level.DETAIL, "${it.serial} ${it.state}") }
            if (usbDevices.any { it.state == "unauthorized" }) {
                r.next("A USB device is unauthorized: unlock it and accept the 'Allow USB debugging' prompt.")
            }
        }
        return wifiConnected()
    }

    private fun checkMdns(): Boolean {
        r.step("discovery", "Wi-Fi discovery (mDNS)")
        val check = adbQ("mdns", "check").text.trim()
        if (Regex("unavailable|error|not available", RegexOption.IGNORE_CASE).containsMatchIn(check)) {
            r.bad("adb's mDNS backend is unavailable: $check")
            r.next("Restart the adb server; if it persists, update Platform Tools.")
            r.action(ActionKind.RESTART)
        } else {
            r.ok("adb mDNS backend: $check")
        }
        if (awaitServices()) { reportServices(); return true }
        if (pairingServices.isNotEmpty()) {
            r.info("A pairing service is visible (the phone's pairing dialog is open):")
            pairingServices.forEach { r.log(Level.DETAIL, "${it.name} ${it.address}") }
        }

        r.warn("adb sees no phone advertising wireless debugging")
        val seen = bonjourSees(CONNECT_TYPE)
        if (seen == null) {
            r.info("No Bonjour browser on this $pc to double-check adb's discovery.")
        } else {
            r.info("Asking ${host.displayName} Bonjour directly (3 s)...")
        }
        if (!seen.isNullOrEmpty()) {
            r.warn("${host.displayName} can see the phone (${seen.joinToString(" ")}) but adb cannot: adb's discovery is stale")
            val first = seen.first()
            val resolved = bonjourResolve(first, CONNECT_TYPE)
            if (resolved != null) r.info("Bonjour resolves it to $resolved")
            if (!serverRestarted && fix) {
                doRestart()
                if (awaitServices()) { r.fixed("Discovery is back"); reportServices(); return true }
            } else {
                r.next("Restart the adb server to refresh discovery.")
                r.action(ActionKind.RESTART)
            }
            if (resolved != null) {
                connectServices = listOf(Svc(first, resolved)) // let the connect step try it directly
                return true
            }
            return false
        }
        r.bad("Nothing on this network advertises wireless debugging")
        r.next("On the phone: Developer options > Wireless debugging must be ON and show an IP. It switches itself off after a Wi-Fi change; toggle it off and on.")
        r.next("If it is on, your network may block mDNS: connect by the IP:port shown on that screen.")
        r.action(ActionKind.ENABLE_WIRELESS_DEBUGGING)
        r.action(ActionKind.MANUAL_CONNECT)
        if (!serverRestarted && fix) {
            doRestart()
            if (awaitServices()) { r.fixed("Discovery is back"); reportServices(); return true }
        }
        return false
    }

    private fun reportServices() = connectServices.forEach { r.ok("Found ${it.name} at ${it.address}") }

    private fun checkConnect(): Boolean {
        r.step("connect", "Connect")
        var tried = false
        for (s in connectServices) {
            if (serviceConnected(s)) { r.ok("${s.name} is already connected (${s.address})"); continue }
            tried = true
            if (!fix) {
                r.next("Connect to ${s.address}.")
                r.action(ActionKind.CONNECT, s.address)
                continue
            }
            when (doConnect(s.address)) {
                ConnectResult.REFUSED -> explainConnectFailure(s.address)
                ConnectResult.OTHER -> connectFailed = true
                ConnectResult.OK -> Unit
            }
        }
        if (!tried) r.ok("Every advertised phone is connected")
        return !connectFailed
    }

    private fun checkPairing(): Boolean {
        r.step("pairing", "Pairing")
        if (!needsPairing) { r.ok("No sign of a lost pairing"); return true }
        val hint = pairingServices.firstOrNull { it.address.startsWith("$pairHint:") }?.address
            ?: pairingServices.firstOrNull()?.address.orEmpty()
        r.bad("This $pc must pair with the phone again (only you can read the code off the phone)")
        r.next("On the phone: Wireless debugging > Pair device with pairing code. Then enter its IP:port and 6-digit code.")
        r.action(ActionKind.PAIR, hint)
        return false
    }

    private fun checkNetwork() {
        r.step("network", "Network")
        val target = connectServices.firstOrNull()?.address ?: pairingServices.firstOrNull()?.address
        val phoneIp = target?.substringBeforeLast(':') ?: pairHint.ifBlank { null }
        host.describeNetwork(r)
        if (phoneIp != null) {
            val match = Net.sameSubnet(phoneIp)
            if (match != null) {
                r.ok("Phone $phoneIp is on the same subnet as the $pc (${match.iface} ${match.ip})")
            } else {
                r.bad("Phone $phoneIp is not on any of this $pc's subnets")
                r.next("Join both to the same Wi-Fi network (guest networks and separate 2.4/5 GHz names are often different subnets).")
            }
            if (host.ping(phoneIp)) r.ok("Phone answers ping")
            else r.warn("Phone does not answer ping (some phones never do; together with a connect timeout it points to client isolation)")
        } else {
            r.info("Phone IP unknown (nothing advertised); subnet check skipped.")
        }
        val tunnels = host.vpnTunnels()
        if (tunnels.isNotEmpty()) {
            r.warn("VPN / tunnel active:")
            tunnels.forEach { r.log(Level.DETAIL, it) }
            r.next("VPNs often route or block LAN traffic and mDNS. Disconnect it (or allow local network access in its settings) and run the doctor again.")
        } else {
            r.ok("No VPN tunnel with an IPv4 address")
        }
        host.checkFirewall(r)
    }

    private fun checkPermission() {
        r.step("permission", host.permissionTitle)
        host.checkPermission(r)
    }

    private fun checkRouter() {
        r.step("router", "Router")
        r.info("If the subnet matches and there is no VPN but the phone still times out or never appears, the router probably isolates Wi-Fi clients.")
        r.next("Turn off AP/client isolation (common on guest and office networks), put the $pc on the phone's hotspot, or use USB below.")
    }

    private fun checkUsb() {
        r.step("usb", "USB fallback")
        if (usbDevices.any { it.state == "device" }) {
            r.info("A USB device is attached; it can be switched to Wi-Fi on port $TCP_PORT (adb tcpip).")
            r.action(ActionKind.USB_TO_WIFI)
        } else {
            r.next("Plug the phone in by USB, then use USB to Wi-Fi (adb tcpip $TCP_PORT + adb connect).")
        }
    }

    private fun installHint() = buildString {
        append("Install Platform Tools: Android Studio > Settings > Languages & Frameworks > Android SDK > SDK Tools")
        if (host == MacHost) append(", or: brew install --cask android-platform-tools")
    }

    companion object {
        const val MIN_ADB_MAJOR = 30 // adb pair / mdns need platform-tools 30+
        const val TCP_PORT = 5555
        private const val CONNECT_TYPE = "_adb-tls-connect._tcp"
        private val HOST_PORT = Regex("^\\d{1,3}(\\.\\d{1,3}){3}:\\d{1,5}$")
        private val NETWORK_SERIAL = Regex("_adb-tls-connect|\\d+\\.\\d+\\.\\d+\\.\\d+:\\d+")

        fun validHostPort(s: String) = HOST_PORT.matches(s)
        private fun isNetworkSerial(serial: String) = NETWORK_SERIAL.containsMatchIn(serial)
    }
}
