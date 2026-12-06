package com.redfox.adbdoctor.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemReportTest {

    private val context = ProblemReport.Context("2.0.0", "Android Studio", "Mac OS X 27.2", "jdoe", "/Users/jdoe")

    @Test
    fun reportHasNoPersonalDetails() {
        val report = DoctorReport().apply {
            listOf(
                "@@step\tadb\tadb binary",
                "@@log\tok\tUsing /Users/jdoe/Library/Android/sdk/platform-tools/adb (Version 37)",
                "@@step\tnetwork\tNetwork",
                "@@log\tinfo\tMac Wi-Fi network: Jdoe Home 5G (the phone must be on the same one)",
                "@@log\tok\tFound adb-RZCX51G2MZA-7TDreP at 192.168.0.9:40343",
                "@@result\tnot_connected\tPair this Mac with the phone again.",
            ).mapNotNull { DoctorEvent.parse(it) }.forEach(::apply)
        }
        val devices = listOf(
            DoctorEvent.Device("adb-RZCX51G2MZA-7TDreP._adb-tls-connect._tcp", "device", DoctorEvent.Transport.WIFI, "SM S911B"),
            DoctorEvent.Device("R5CX12345678", "device", DoctorEvent.Transport.USB, "Pixel 8"),
        )
        val text = ProblemReport.build(context, report, devices, emptyList(), "It stopped after jdoe's update")

        listOf("jdoe", "/Users/", "RZCX51G2MZA", "7TDreP", "R5CX12345678", "Home 5G").forEach {
            assertFalse("report still contains '$it':\n$text", text.contains(it, ignoreCase = true))
        }
        listOf("SM S911B", "Pixel 8", "192.168.0.9:40343", "~/Library/Android/sdk", "adb-<device-1>", "not_connected").forEach {
            assertTrue("report lost '$it':\n$text", text.contains(it))
        }
    }

    @Test
    fun mailtoIsEncodedAndAddressed() {
        val url = ProblemReport.mailto("a & b\nline two")
        assertTrue(url.startsWith("mailto:${ProblemReport.EMAIL}?subject="))
        assertTrue(url.contains("a%20%26%20b%0Aline%20two"))
    }
}
