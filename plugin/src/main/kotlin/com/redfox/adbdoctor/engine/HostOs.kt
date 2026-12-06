package com.redfox.adbdoctor.engine

import com.redfox.adbdoctor.engine.DoctorEvent.ActionKind
import java.io.File
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Everything the doctor does differently per operating system: where adb lives, Bonjour, the firewall and
 * the permission that can block local network access. The checks themselves live in [Doctor].
 */
interface HostOs {
    val displayName: String
    /** What to call this machine in messages: "this Mac", "this PC". */
    val computer: String
    val adbExecutable: String get() = "adb"
    val defaultSdkDirs: List<File>
    /** Title of the step that checks [checkPermission]. */
    val permissionTitle: String

    /** Instance names advertising [type], straight from the OS's Bonjour; null when it has none. */
    fun bonjourBrowse(type: String, seconds: Double): List<String>?
    fun bonjourResolve(name: String, type: String): String?
    fun portHolder(port: Int): String?
    fun ping(ip: String): Boolean
    /** Logs this machine's address and Wi-Fi network. */
    fun describeNetwork(r: Reporter)
    fun vpnTunnels(): List<String>
    fun checkFirewall(r: Reporter)
    fun checkPermission(r: Reporter)

    /** The text and button label for a settings fix, or null when this OS has no such page. */
    fun settingsFix(kind: ActionKind): Pair<String, String>? = null
    fun openSettings(kind: ActionKind): Boolean = false

    companion object {
        fun current(): HostOs {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                os.startsWith("mac") -> MacHost
                os.startsWith("windows") -> WindowsHost
                else -> LinuxHost
            }
        }
    }
}

/** Network checks that work the same everywhere, through the JDK. */
object Net {
    data class Address(val iface: String, val label: String, val ip: String, val prefix: Int)

    fun ipv4Addresses(): List<Address> = runCatching {
        NetworkInterface.networkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { ni ->
                ni.interfaceAddresses.filter { it.address is Inet4Address }
                    .map { Address(ni.name, ni.displayName ?: ni.name, it.address.hostAddress, it.networkPrefixLength.toInt()) }
            }
    }.getOrDefault(emptyList())

    /** The local address on the same subnet as [ip], if any. */
    fun sameSubnet(ip: String, addresses: List<Address> = ipv4Addresses()): Address? {
        val target = toInt(ip) ?: return null
        return addresses.firstOrNull { a ->
            val mine = toInt(a.ip) ?: return@firstOrNull false
            val mask = if (a.prefix <= 0) 0 else (-1 shl (32 - a.prefix.coerceAtMost(32)))
            a.prefix in 1..32 && (mine and mask) == (target and mask)
        }
    }

    fun toInt(ip: String): Int? {
        val parts = ip.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return null
        return parts.fold(0) { acc, p -> (acc shl 8) or p }
    }

    /** "open", "refused" or "timeout": what happened when connecting to [ip]:[port]. */
    fun probe(ip: String, port: Int, timeoutMs: Int = 3_000): String = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
        "open"
    } catch (e: ConnectException) {
        if (e.message.orEmpty().contains("refused", ignoreCase = true)) "refused" else "timeout"
    } catch (_: Exception) {
        "timeout"
    }

    /** Interfaces that look like a VPN tunnel and carry an IPv4 address. */
    fun tunnels(pattern: Regex): List<String> = ipv4Addresses()
        .filter { pattern.containsMatchIn(it.iface) || pattern.containsMatchIn(it.label) }
        .map { "${it.iface} ${it.ip}" }
        .distinct()
}

object MacHost : HostOs {
    override val displayName = "macOS"
    override val computer = "Mac"
    override val defaultSdkDirs = listOf(File(System.getProperty("user.home"), "Library/Android/sdk"))
    override val permissionTitle = "macOS Local Network permission"
    private const val LOCAL_NETWORK_URL = "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork"
    private const val FIREWALL_URL = "x-apple.systempreferences:com.apple.Network-Settings.extension?Firewall"
    private const val SOCKETFILTERFW = "/usr/libexec/ApplicationFirewall/socketfilterfw"

    override fun bonjourBrowse(type: String, seconds: Double): List<String> =
        Shell.runFor(listOf("dns-sd", "-B", type, "local."), seconds).lines()
            .filter { " Add " in it }
            .mapNotNull { it.trim().split(Regex("\\s+")).lastOrNull() }
            .distinct()

    override fun bonjourResolve(name: String, type: String): String? = resolveWithDnsSd("dns-sd", name, type)

    override fun portHolder(port: Int) = lsofHolder(port)

    override fun ping(ip: String) = Shell.run(listOf("ping", "-c", "1", "-t", "2", ip), 4).exitCode == 0

    override fun describeNetwork(r: Reporter) {
        val ip = Shell.run(listOf("ipconfig", "getifaddr", "en0"), 3).text.trim()
        if (ip.isNotEmpty()) r.ok("Mac Wi-Fi (en0): $ip") else r.warn("Mac has no IPv4 address on en0 (Wi-Fi off, or on Ethernet?)")
        val ssid = Shell.run(listOf("ipconfig", "getsummary", "en0"), 3).text.lines()
            .firstOrNull { it.trim().startsWith("SSID :") }?.substringAfter(" : ")?.trim()
        if (!ssid.isNullOrEmpty()) r.info("Mac Wi-Fi network: $ssid (the phone must be on the same one)")
    }

    override fun vpnTunnels(): List<String> {
        val services = Shell.run(listOf("scutil", "--nc", "list"), 3).text.lines()
            .filter { it.contains("(Connected)", ignoreCase = true) }.map { it.trim() }
        return services + Net.tunnels(Regex("^utun"))
    }

    override fun checkFirewall(r: Reporter) {
        if (!File(SOCKETFILTERFW).canExecute()) return
        val global = Shell.run(listOf(SOCKETFILTERFW, "--getglobalstate"), 3).text
        val blockAll = Shell.run(listOf(SOCKETFILTERFW, "--getblockall"), 3).text
        when {
            Regex("enabled|blocking all", RegexOption.IGNORE_CASE).containsMatchIn(blockAll) -> {
                r.bad("macOS firewall blocks all incoming connections (this kills mDNS replies)")
                r.next("System Settings > Network > Firewall > Options: turn off 'Block all incoming connections'.")
                r.action(ActionKind.FIREWALL_SETTINGS)
            }
            global.contains("enabled", ignoreCase = true) ->
                r.info("macOS firewall is on. Usually fine; if discovery fails, allow 'adb' in Firewall > Options.")
            else -> r.ok("macOS firewall is off")
        }
    }

    override fun checkPermission(r: Reporter) {
        r.info("macOS asks per app before it may talk to devices on your LAN. A denied app sees no phones and cannot connect.")
        r.next("System Settings > Privacy & Security > Local Network: turn ON Android Studio and your terminal app.")
        r.action(ActionKind.LOCAL_NETWORK)
    }

    override fun settingsFix(kind: ActionKind) = when (kind) {
        ActionKind.LOCAL_NETWORK -> "Allow Android Studio under Privacy & Security › Local Network (macOS blocks LAN access per app)." to "Open Settings"
        ActionKind.FIREWALL_SETTINGS -> "Turn off 'Block all incoming connections' in the macOS firewall." to "Open Settings"
        else -> null
    }

    override fun openSettings(kind: ActionKind): Boolean {
        val url = when (kind) {
            ActionKind.LOCAL_NETWORK -> LOCAL_NETWORK_URL
            ActionKind.FIREWALL_SETTINGS -> FIREWALL_URL
            else -> return false
        }
        return Shell.run(listOf("open", url), 5).exitCode == 0
    }
}

object WindowsHost : HostOs {
    override val displayName = "Windows"
    override val computer = "PC"
    override val adbExecutable = "adb.exe"
    override val defaultSdkDirs = listOfNotNull(System.getenv("LOCALAPPDATA")?.let { File(it, "Android\\Sdk") })
    override val permissionTitle = "Windows network profile"

    // Bonjour for Windows (installed with iTunes and some printers) ships dns-sd.exe; most PCs don't have it.
    private val dnsSd: String? by lazy {
        Shell.which("dns-sd.exe", listOfNotNull(System.getenv("ProgramFiles")?.let { "$it\\Bonjour" }))
    }

    override fun bonjourBrowse(type: String, seconds: Double): List<String>? {
        val exe = dnsSd ?: return null
        return Shell.runFor(listOf(exe, "-B", type, "local."), seconds).lines()
            .filter { " Add " in it }
            .mapNotNull { it.trim().split(Regex("\\s+")).lastOrNull() }
            .distinct()
    }

    override fun bonjourResolve(name: String, type: String): String? = dnsSd?.let { resolveWithDnsSd(it, name, type) }

    override fun portHolder(port: Int): String? {
        val pid = Shell.run(listOf("netstat", "-ano", "-p", "TCP"), 5).text.lines()
            .map { it.trim().split(Regex("\\s+")) }
            .firstOrNull { it.size >= 5 && it[1].endsWith(":$port") && it[3].equals("LISTENING", true) }
            ?.get(4) ?: return null
        val name = Shell.run(listOf("tasklist", "/FI", "PID eq $pid", "/FO", "CSV", "/NH"), 5).text
            .lineSequence().firstOrNull()?.split("\",\"")?.firstOrNull()?.trim('"')
        return "${name?.takeIf { it.isNotBlank() && !it.startsWith("INFO") } ?: "process"} (pid $pid)"
    }

    // Windows' ping exits 0 even for "Destination host unreachable"; only a TTL line is a real reply.
    override fun ping(ip: String) = Shell.run(listOf("ping", "-n", "1", "-w", "2000", ip), 5).text.contains("TTL=", ignoreCase = true)

    override fun describeNetwork(r: Reporter) {
        val addresses = Net.ipv4Addresses().filter { !it.ip.startsWith("169.254.") }
        if (addresses.isEmpty()) r.warn("This PC has no IPv4 address on any network")
        addresses.forEach { r.ok("PC address: ${it.ip} (${it.label})") }
        val ssid = Shell.run(listOf("netsh", "wlan", "show", "interfaces"), 5).text.lines()
            .firstOrNull { Regex("^\\s*SSID\\s*:").containsMatchIn(it) }?.substringAfter(":")?.trim()
        if (!ssid.isNullOrEmpty()) r.info("Wi-Fi network: $ssid (the phone must be on the same one)")
    }

    override fun vpnTunnels(): List<String> =
        Net.tunnels(Regex("vpn|tap-|wireguard|wintun|tailscale|zerotier|openvpn|anyconnect|cisco|fortinet|globalprotect|pangp|nordlynx", RegexOption.IGNORE_CASE))

    override fun checkFirewall(r: Reporter) {
        // Clicking Cancel on the first "Allow access" prompt for adb.exe leaves a rule that blocks it for good.
        val blocking = powershell(
            "Get-NetFirewallApplicationFilter -ErrorAction SilentlyContinue | Where-Object { \$_.Program -like '*adb.exe' } | " +
                "Get-NetFirewallRule | Where-Object { \$_.Enabled -eq 'True' -and \$_.Action -eq 'Block' -and \$_.Direction -eq 'Inbound' } | " +
                "Measure-Object | Select-Object -ExpandProperty Count",
        ).trim().toIntOrNull()
        val state = Shell.run(listOf("netsh", "advfirewall", "show", "currentprofile", "state"), 5).text
        val on = Regex("State\\s+ON", RegexOption.IGNORE_CASE).containsMatchIn(state)
        when {
            blocking != null && blocking > 0 -> {
                r.bad("Windows Firewall has a rule that blocks adb.exe (usually from clicking Cancel on its first 'Allow access' prompt)")
                r.next("Windows Security > Firewall & network protection > Allow an app through firewall: tick adb.exe for Private networks.")
                r.action(ActionKind.FIREWALL_SETTINGS)
            }
            on -> r.info("Windows Defender Firewall is on. Usually fine; if discovery fails, allow adb.exe through it.")
            state.isNotBlank() -> r.ok("Windows Defender Firewall is off for this network")
        }
    }

    override fun checkPermission(r: Reporter) {
        val categories = powershell("Get-NetConnectionProfile | Select-Object -ExpandProperty NetworkCategory").lines()
            .map { it.trim() }.filter { it.isNotEmpty() }
        when {
            categories.isEmpty() -> r.info("Could not read the network profile. A Public profile blocks discovery; Private allows it.")
            categories.any { it.equals("Public", true) } -> {
                r.bad("Windows treats this network as Public, which blocks discovery and incoming connections")
                r.next("Settings > Network & internet > Wi-Fi (or Ethernet) > this network: set Network profile type to Private.")
                r.action(ActionKind.NETWORK_PROFILE)
            }
            else -> r.ok("Network profile is ${categories.joinToString()}: discovery is allowed")
        }
    }

    override fun settingsFix(kind: ActionKind) = when (kind) {
        ActionKind.NETWORK_PROFILE -> "Windows treats this network as Public. Set it to Private so the phone can be found." to "Open Settings"
        ActionKind.FIREWALL_SETTINGS -> "Allow adb.exe through Windows Firewall for Private networks." to "Open Firewall"
        else -> null
    }

    override fun openSettings(kind: ActionKind): Boolean {
        val command = when (kind) {
            ActionKind.NETWORK_PROFILE -> listOf("explorer.exe", "ms-settings:network-status")
            ActionKind.FIREWALL_SETTINGS -> listOf("control.exe", "/name", "Microsoft.WindowsFirewall", "/page", "pageConfigureApps")
            else -> return false
        }
        return runCatching { ProcessBuilder(command).start(); true }.getOrDefault(false)
    }

    private fun powershell(script: String) =
        Shell.run(listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script), 20).text
}

object LinuxHost : HostOs {
    override val displayName = "Linux"
    override val computer = "computer"
    override val defaultSdkDirs = listOf(File(System.getProperty("user.home"), "Android/Sdk"))
    override val permissionTitle = "Local network access"

    override fun bonjourBrowse(type: String, seconds: Double): List<String>? {
        Shell.which("avahi-browse") ?: return null
        return Shell.run(listOf("avahi-browse", "-t", "-p", type), seconds.toLong().coerceAtLeast(3)).text.lines()
            .map { it.split(';') }
            .filter { it.size >= 4 && it[0] == "+" }
            .map { unescape(it[3]) }
            .distinct()
    }

    override fun bonjourResolve(name: String, type: String): String? {
        Shell.which("avahi-browse") ?: return null
        return Shell.run(listOf("avahi-browse", "-t", "-p", "-r", type), 5).text.lines()
            .map { it.split(';') }
            .firstOrNull { it.size >= 9 && it[0] == "=" && it[2] == "IPv4" && unescape(it[3]) == name }
            ?.let { "${it[7]}:${it[8]}" }
    }

    override fun portHolder(port: Int) = lsofHolder(port)

    override fun ping(ip: String) = Shell.run(listOf("ping", "-c", "1", "-W", "2", ip), 4).exitCode == 0

    override fun describeNetwork(r: Reporter) {
        val addresses = Net.ipv4Addresses()
        if (addresses.isEmpty()) r.warn("This computer has no IPv4 address on any network")
        addresses.forEach { r.ok("Address: ${it.ip} (${it.iface})") }
        val ssid = Shell.run(listOf("nmcli", "-t", "-f", "active,ssid", "dev", "wifi"), 5).text.lines()
            .firstOrNull { it.startsWith("yes:") }?.removePrefix("yes:")
        if (!ssid.isNullOrEmpty()) r.info("Wi-Fi network: $ssid (the phone must be on the same one)")
    }

    override fun vpnTunnels() = Net.tunnels(Regex("^(tun|tap|wg|ppp|tailscale|zt|ipsec|vpn|nordlynx)"))

    override fun checkFirewall(r: Reporter) {
        val firewalld = Shell.run(listOf("firewall-cmd", "--state"), 5)
        if (firewalld.exitCode == 0 && firewalld.text.contains("running")) {
            r.info("firewalld is running. If discovery fails, allow mDNS: sudo firewall-cmd --add-service=mdns")
            return
        }
        val ufw = Shell.run(listOf("systemctl", "is-active", "ufw"), 5).text.trim()
        if (ufw == "active") {
            r.info("ufw is active. If discovery fails, allow mDNS: sudo ufw allow 5353/udp")
        } else {
            r.ok("No firewall service (firewalld or ufw) is running")
        }
    }

    override fun checkPermission(r: Reporter) {
        r.ok("Linux has no per-app local network permission")
    }

    // avahi-browse -p escapes spaces and punctuation as \032 (decimal).
    private fun unescape(s: String) = Regex("""\\(\d{3})""").replace(s) { it.groupValues[1].toInt().toChar().toString() }
}

private fun lsofHolder(port: Int): String? = Shell.run(listOf("lsof", "-nP", "-iTCP:$port", "-sTCP:LISTEN"), 5).text.lines()
    .drop(1).mapNotNull { line -> line.trim().split(Regex("\\s+")).takeIf { it.size > 1 }?.let { "${it[0]} (pid ${it[1]})" } }
    .distinct().joinToString(" ").ifBlank { null }

/** dns-sd -L then -G: instance name to IP:port, even when adb's own discovery is stale. */
private fun resolveWithDnsSd(exe: String, name: String, type: String): String? {
    val hostPort = Shell.runFor(listOf(exe, "-L", name, type, "local."), 2.0).lines()
        .firstNotNullOfOrNull { Regex("can be reached at (\\S+)").find(it)?.groupValues?.get(1) } ?: return null
    val host = hostPort.substringBeforeLast(':')
    val port = hostPort.substringAfterLast(':')
    val ip = Shell.runFor(listOf(exe, "-G", "v4", host), 2.0).lines()
        .filter { " Add " in it }
        .firstNotNullOfOrNull { line -> line.trim().split(Regex("\\s+")).firstOrNull { Net.toInt(it) != null } } ?: return null
    return "$ip:$port"
}
