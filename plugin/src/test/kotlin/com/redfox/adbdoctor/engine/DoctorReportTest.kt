package com.redfox.adbdoctor.engine

import com.redfox.adbdoctor.engine.DoctorEvent.ActionKind
import com.redfox.adbdoctor.engine.DoctorEvent.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoctorReportTest {

    private fun report(vararg lines: String) = DoctorReport().apply {
        lines.mapNotNull { DoctorEvent.parse(it) }.forEach(::apply)
    }

    private fun DoctorReport.step(id: String) = steps.first { it.id == id }

    @Test
    fun parsesEveryLineType() {
        assertEquals(DoctorEvent.Step("adb", "adb binary"), DoctorEvent.parse("@@step\tadb\tadb binary"))
        assertEquals(DoctorEvent.Log(Level.FIXED, "Paired"), DoctorEvent.parse("@@log\tfixed\tPaired"))
        assertEquals(DoctorEvent.Action(ActionKind.PAIR, "192.168.0.9:37000"), DoctorEvent.parse("@@action\tpair\t192.168.0.9:37000"))
        assertEquals(DoctorEvent.Action(ActionKind.RESTART, ""), DoctorEvent.parse("@@action\trestart\t"))
        assertEquals(
            DoctorEvent.Device("adb-X._adb-tls-connect._tcp", "device", DoctorEvent.Transport.WIFI, "SM S911B"),
            DoctorEvent.parse("@@device\tadb-X._adb-tls-connect._tcp\tdevice\twifi\tSM S911B"),
        )
        assertEquals(
            DoctorEvent.Service(DoctorEvent.ServiceKind.CONNECT, "adb-X", "192.168.0.9:40343", true),
            DoctorEvent.parse("@@service\tconnect\tadb-X\t192.168.0.9:40343\t1"),
        )
        assertEquals(DoctorEvent.Result(DoctorEvent.Outcome.NO_ADB, "x"), DoctorEvent.parse("@@result\tno_adb\tx"))
    }

    @Test
    fun ignoresNoiseAndTreatsNewActionsAsUnknown() {
        assertNull(DoctorEvent.parse("random adb output"))
        assertNull(DoctorEvent.parse("@@log\tshouting\tx"))
        assertEquals(ActionKind.UNKNOWN, (DoctorEvent.parse("@@action\tfrom_the_future\t") as DoctorEvent.Action).kind)
    }

    @Test
    fun failureFollowedByFixIsFixed() {
        val r = report(
            "@@step\tserver\tadb server",
            "@@log\tfail\tadb server did not answer",
            "@@log\tfixed\tadb server restarted",
            "@@result\tconnected\tok",
        )
        assertEquals(StepStatus.FIXED, r.step("server").status)
        assertEquals("adb server restarted", r.step("server").headline)
    }

    @Test
    fun failureAfterFixStillFails() {
        val logs = listOf(DoctorEvent.Log(Level.FIXED, "restarted"), DoctorEvent.Log(Level.FAIL, "still broken"))
        assertEquals(StepStatus.FAIL, DoctorReport.statusOf(logs))
    }

    @Test
    fun lostPairingRun() {
        val r = report(
            "@@step\tadb\tadb binary", "@@log\tok\tUsing adb",
            "@@step\tserver\tadb server", "@@log\tok\tresponding",
            "@@step\tdevices\tDevices adb already knows", "@@log\tinfo\tNo devices attached",
            "@@step\tdiscovery\tWi-Fi discovery (mDNS)", "@@log\tok\tAdvertising", "@@log\tdetail\tadb-X 192.168.0.9:40343",
            "@@step\tconnect\tConnect", "@@log\tfail\tpairing is lost", "@@log\tnext\tPair again",
            "@@step\tpairing\tPairing", "@@log\tfail\tmust pair", "@@action\tpair\t",
            "@@step\tnetwork\tNetwork", "@@log\twarn\tVPN", "@@action\tlocal_network\t", "@@action\tpair\t",
            "@@result\tnot_connected\tPair this Mac with the phone again.",
        )
        assertEquals(StepStatus.INFO, r.step("devices").status)
        assertEquals(StepStatus.FAIL, r.step("connect").status)
        assertEquals(listOf("Pair again"), r.step("connect").hints)
        assertEquals(StepStatus.WARN, r.step("network").status)
        assertEquals(StepStatus.SKIPPED, r.step("usb").status)
        assertEquals(listOf(ActionKind.PAIR, ActionKind.LOCAL_NETWORK), r.actions.map { it.kind }.distinct())
        assertEquals(DoctorEvent.Outcome.NOT_CONNECTED, r.result?.outcome)
    }

    @Test
    fun abortKeepsWhatTheRunningStepFound() {
        val r = report("@@step\tadb\tadb binary", "@@log\tok\tUsing adb", "@@step\tserver\tadb server")
        assertEquals(StepStatus.RUNNING, r.step("server").status)
        r.abort()
        assertEquals(StepStatus.INFO, r.step("server").status)
        assertTrue(r.steps.drop(2).all { it.status == StepStatus.PENDING })
    }

    @Test
    fun catalogMatchesTheScript() {
        // Every step id the script emits must be in the catalog, in the same order.
        val script = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "adb-doctor.sh") }.first { it.exists() }.readText()
        val ids = Regex("""^\s*step (\w+) """, RegexOption.MULTILINE).findAll(script).map { it.groupValues[1] }.toList()
        assertEquals(StepCatalog.steps.map { it.id }, ids)
    }
}
