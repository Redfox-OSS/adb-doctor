package com.redfox.adbdoctor.engine

import com.redfox.adbdoctor.engine.DoctorEvent.ActionKind
import com.redfox.adbdoctor.engine.DoctorEvent.Level
import com.redfox.adbdoctor.engine.DoctorEvent.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The same scenarios as tests/run.sh, against [Doctor] with a fake adb and a fake OS. */
class DoctorTest {

    private val phone = "adb-FAKE123-abc\t_adb-tls-connect._tcp\t192.0.2.9:40343"
    private val pairing = "adb-FAKE123-abc\t_adb-tls-pairing._tcp\t192.0.2.9:37000"
    private val noWait = Overrides(bonjour = emptyList(), resolve = "", waitMs = 0)

    private class FakeAdb(
        var devices: List<String> = emptyList(),
        var services: List<String> = emptyList(),
        var connectOk: Boolean = false,
        var pairOk: Boolean = true,
        var hang: Boolean = false,
    ) : Adb {
        override val path = "/fake/adb"
        val calls = mutableListOf<String>()
        val stdins = mutableListOf<String>()
        var paired = false
        var connected: String? = null

        override fun run(vararg args: String, timeoutSeconds: Long, stdin: CharArray?): Adb.Output {
            calls += args.joinToString(" ")
            stdin?.let { stdins += String(it) }
            return when (args[0]) {
                "version" -> out("Android Debug Bridge version 1.0.41\nVersion 37.0.3-fake")
                "devices" -> if (hang) Adb.Output("", -1, timedOut = true) else out(
                    (listOf("List of devices attached") + devices +
                        listOfNotNull(connected?.let { "$it device product:fake model:Fake_Phone device:fake transport_id:7" })).joinToString("\n") + "\n",
                )
                "mdns" -> if (args[1] == "check") out("mdns daemon version [fake]")
                else out((listOf("List of discovered mdns services") + services).joinToString("\n"))
                "connect" -> if (connectOk || paired) { connected = args[1]; out("connected to ${args[1]}") }
                else out("failed to connect to '${args[1]}': Connection refused")
                "pair" -> if (pairOk && stdin?.size == 6) { paired = true; out("Enter pairing code: Successfully paired to ${args[1]} [guid=adb-FAKE]") }
                else Adb.Output("Enter pairing code: error: protocol fault\nFailed: Wrong password or connection was dropped.", 1)
                "disconnect" -> { connected = null; out("disconnected ${args[1]}") }
                "-s" -> if (args.contains("shell")) out("    inet 192.0.2.30/24 brd 192.0.2.255 scope global wlan0") else out("")
                else -> out("")
            }
        }

        private fun out(text: String) = Adb.Output(text, 0)
    }

    private object FakeHost : HostOs {
        override val displayName = "macOS"
        override val computer = "Mac"
        override val defaultSdkDirs = emptyList<File>()
        override val permissionTitle = "macOS Local Network permission"
        override fun bonjourBrowse(type: String, seconds: Double) = emptyList<String>()
        override fun bonjourResolve(name: String, type: String): String? = null
        override fun portHolder(port: Int): String? = null
        override fun ping(ip: String) = false
        override fun describeNetwork(r: Reporter) = Unit
        override fun vpnTunnels() = emptyList<String>()
        override fun checkFirewall(r: Reporter) = Unit
        override fun checkPermission(r: Reporter) = r.action(ActionKind.LOCAL_NETWORK)
    }

    private class Run(val code: Int, val events: List<DoctorEvent>) {
        val logs get() = events.filterIsInstance<DoctorEvent.Log>()
        val actions get() = events.filterIsInstance<DoctorEvent.Action>()
        val steps get() = events.filterIsInstance<DoctorEvent.Step>().map { it.id }
        val result get() = events.filterIsInstance<DoctorEvent.Result>().single()
        fun has(text: String) = logs.any { it.text.contains(text) }
        fun has(level: Level, prefix: String) = logs.any { it.level == level && it.text.startsWith(prefix) }
        fun action(kind: ActionKind) = actions.firstOrNull { it.kind == kind }
    }

    private fun doctor(adb: Adb?, fix: Boolean, overrides: Overrides, events: MutableList<DoctorEvent>) =
        Doctor(FakeHost, Reporter { events += it }, fix, findAdb = { adb }, overrides = overrides, sleep = {})

    private fun diagnose(adb: Adb?, fix: Boolean = false, overrides: Overrides = noWait): Run {
        val events = mutableListOf<DoctorEvent>()
        val code = doctor(adb, fix, overrides, events).diagnose()
        return Run(code, events)
    }

    private fun command(adb: Adb, block: Doctor.() -> Boolean): Pair<Boolean, Run> {
        val events = mutableListOf<DoctorEvent>()
        val ok = doctor(adb, false, noWait, events).block()
        return ok to Run(if (ok) 0 else 1, events)
    }

    @Test fun healthy() {
        val run = diagnose(FakeAdb(devices = listOf("adb-FAKE123-abc._adb-tls-connect._tcp device product:x model:SM_S911B device:x transport_id:3"), services = listOf(phone)))
        assertEquals(Outcome.CONNECTED, run.result.outcome)
        assertTrue(run.result.text.startsWith("Connected over Wi-Fi: SM S911B"))
        assertEquals(0, run.code)
        assertFalse("healthy skips network", "network" in run.steps)
    }

    @Test fun lostPairing() {
        val run = diagnose(FakeAdb(services = listOf(phone)), fix = true, overrides = noWait.copy(probe = "open"))
        assertTrue(run.has("pairing is lost"))
        assertNotNull(run.action(ActionKind.PAIR))
        assertTrue(run.result.text.startsWith("Pair this Mac"))
        assertEquals(1, run.code)
    }

    @Test fun pairActionCarriesThePairingAddress() {
        val run = diagnose(FakeAdb(services = listOf(phone, pairing)), fix = true, overrides = noWait.copy(probe = "open"))
        assertEquals("192.0.2.9:37000", run.action(ActionKind.PAIR)?.arg)
    }

    @Test fun portChanged() {
        val run = diagnose(FakeAdb(services = listOf(phone)), fix = true, overrides = noWait.copy(probe = "refused"))
        assertTrue(run.has("port changed"))
        assertNotNull(run.action(ActionKind.RESTART))
    }

    @Test fun staleDiscoveryRestartsAndConnectsToTheResolvedAddress() {
        val adb = FakeAdb(connectOk = true)
        val run = diagnose(adb, fix = true, overrides = noWait.copy(bonjour = listOf("adb-FAKE123-abc"), resolve = "192.0.2.9:40343"))
        assertTrue(run.has("discovery is stale"))
        assertTrue(adb.calls.any { it == "kill-server" })
        assertTrue(adb.calls.any { it == "connect 192.0.2.9:40343" })
    }

    @Test fun nothingAdvertised() {
        val run = diagnose(FakeAdb())
        assertTrue(run.has("Nothing on this network advertises"))
        assertNotNull(run.action(ActionKind.MANUAL_CONNECT))
        assertNotNull(run.action(ActionKind.ENABLE_WIRELESS_DEBUGGING))
        assertTrue("network" in run.steps)
        assertNotNull(run.action(ActionKind.LOCAL_NETWORK))
    }

    @Test fun readOnlyChangesNothing() {
        val adb = FakeAdb(services = listOf(phone))
        diagnose(adb, overrides = noWait.copy(bonjour = listOf("adb-FAKE123-abc")))
        assertFalse(adb.calls.any { it.startsWith("kill-server") })
        assertFalse(adb.calls.any { it.startsWith("connect") })
    }

    @Test fun unauthorized() {
        val run = diagnose(FakeAdb(devices = listOf("192.0.2.9:5555 unauthorized transport_id:9")))
        assertTrue(run.has(Level.FAIL, "Unauthorized over Wi-Fi"))
    }

    @Test fun adbMissing() {
        val run = diagnose(null)
        assertEquals(Outcome.NO_ADB, run.result.outcome)
        assertEquals(2, run.code)
    }

    @Test fun serverHung() {
        val run = diagnose(FakeAdb(hang = true))
        assertTrue(run.has(Level.FAIL, "adb server did not answer"))
        assertNotNull(run.action(ActionKind.RESTART))
    }

    @Test fun pairsThroughStdinOnly() {
        val adb = FakeAdb(connectOk = true)
        val code = "123456".toCharArray()
        val (ok, run) = command(adb) { pair("192.0.2.9:37000", code) }
        assertTrue(ok)
        assertTrue(run.has(Level.FIXED, "Paired with 192.0.2.9:37000"))
        assertFalse("code never on the command line", adb.calls.any { "123456" in it })
        assertEquals(listOf("123456"), adb.stdins)
    }

    @Test fun wrongCode() {
        val (ok, run) = command(FakeAdb(pairOk = false)) { pair("192.0.2.9:37000", "654321".toCharArray()) }
        assertFalse(ok)
        assertTrue(run.has("wrong or expired code"))
    }

    @Test fun shortCodeRejected() {
        val (ok, run) = command(FakeAdb()) { pair("192.0.2.9:37000", "12".toCharArray()) }
        assertFalse(ok)
        assertTrue(run.has("must be 6 digits"))
    }

    @Test fun deviceList() {
        val adb = FakeAdb(
            devices = listOf("adb-FAKE123-abc._adb-tls-connect._tcp device model:SM_S911B", "R5CX123 device usb:1-1 model:Pixel_8"),
            services = listOf(phone, "adb-OTHER-xyz\t_adb-tls-connect._tcp\t192.0.2.20:41000", pairing),
        )
        val (_, run) = command(adb) { listDevices() }
        val devices = run.events.filterIsInstance<DoctorEvent.Device>()
        val services = run.events.filterIsInstance<DoctorEvent.Service>()
        assertTrue(DoctorEvent.Device("adb-FAKE123-abc._adb-tls-connect._tcp", "device", DoctorEvent.Transport.WIFI, "SM S911B") in devices)
        assertTrue(DoctorEvent.Device("R5CX123", "device", DoctorEvent.Transport.USB, "Pixel 8") in devices)
        assertTrue(DoctorEvent.Service(DoctorEvent.ServiceKind.CONNECT, "adb-FAKE123-abc", "192.0.2.9:40343", true) in services)
        assertTrue(DoctorEvent.Service(DoctorEvent.ServiceKind.CONNECT, "adb-OTHER-xyz", "192.0.2.20:41000", false) in services)
        assertTrue(services.any { it.kind == DoctorEvent.ServiceKind.PAIRING })
    }

    @Test fun endToEndPairThenConnect() {
        val adb = FakeAdb(services = listOf(phone))
        val first = diagnose(adb, fix = true, overrides = noWait.copy(probe = "open"))
        assertNotNull(first.action(ActionKind.PAIR))
        val (_, paired) = command(adb) { pair("192.0.2.9:37000", "246810".toCharArray()) }
        assertTrue(paired.has(Level.FIXED, "Connected to 192.0.2.9:40343"))
        assertEquals(Outcome.CONNECTED, diagnose(adb, fix = true).result.outcome)
    }

    @Test fun usbToWifi() {
        val adb = FakeAdb(devices = listOf("R5CX123 device usb:1-1 model:Pixel_8"), connectOk = true)
        val (ok, _) = command(adb) { usbToWifi() }
        assertTrue(ok)
        assertTrue(adb.calls.any { it == "-s R5CX123 tcpip 5555" })
        assertTrue(adb.calls.any { it == "connect 192.0.2.30:5555" })
    }

    @Test fun subnetMatch() {
        val lan = listOf(Net.Address("en0", "Wi-Fi", "192.168.0.5", 24))
        assertEquals("en0", Net.sameSubnet("192.168.0.23", lan)?.iface)
        assertEquals(null, Net.sameSubnet("192.168.1.23", lan))
        assertEquals(null, Net.sameSubnet("not-an-ip", lan))
    }

    @Test fun findsAdbExeOnWindowsStylePaths() {
        val dir = kotlin.io.path.createTempDirectory("adbdoctor").toFile()
        val exe = File(File(dir, "platform-tools").apply { mkdirs() }, "adb.exe").apply { writeText(""); setExecutable(true) }
        val windows = object : HostOs by FakeHost {
            override val adbExecutable = "adb.exe"
            override val defaultSdkDirs = listOf(dir)
        }
        assertEquals(exe.absolutePath, AdbProcess.find(windows, mapOf("PATH" to ""))?.path)
        dir.deleteRecursively()
    }
}
