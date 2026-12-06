package com.redfox.adbdoctor.engine

import org.junit.Assume.assumeTrue
import org.junit.Test

/** Runs this machine's real OS checks and prints what they find. Read-only; skipped unless -Dadbdoctor.smoke=true. */
class HostSmokeTest {
    @Test fun printHostChecks() {
        assumeTrue(System.getProperty("adbdoctor.smoke") == "true")
        val host = HostOs.current()
        val r = Reporter { println("  $it") }
        println("${host.displayName}: adb=${AdbProcess.find(host)?.path}")
        host.describeNetwork(r)
        println("  tunnels=${host.vpnTunnels()}")
        host.checkFirewall(r)
        host.checkPermission(r)
        println("  bonjour=${host.bonjourBrowse("_adb-tls-connect._tcp", 3.0)}")
        host.bonjourBrowse("_adb-tls-connect._tcp", 3.0)?.firstOrNull()?.let { println("  resolve=${host.bonjourResolve(it, "_adb-tls-connect._tcp")}") }
        println("  port5037=${host.portHolder(5037)}")
        Net.ipv4Addresses().forEach { println("  addr=$it") }
    }
}
