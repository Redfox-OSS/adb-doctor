package com.redfox.adbdoctor.engine

/**
 * What the doctor found, one event at a time. The plugin's [Doctor] emits these directly; adb-doctor.sh prints the
 * same events as lines with --machine. The format is documented in docs/PROTOCOL.md;
 * keep the two in sync.
 */
sealed interface DoctorEvent {
    data class Step(val id: String, val title: String) : DoctorEvent
    data class Log(val level: Level, val text: String) : DoctorEvent
    data class Action(val kind: ActionKind, val arg: String) : DoctorEvent
    data class Result(val outcome: Outcome, val text: String) : DoctorEvent
    data class Device(val serial: String, val state: String, val transport: Transport, val model: String) : DoctorEvent
    data class Service(val kind: ServiceKind, val name: String, val address: String, val connected: Boolean) : DoctorEvent
    data class Error(val text: String) : DoctorEvent

    enum class Level { OK, FAIL, WARN, INFO, FIXED, NEXT, DETAIL }
    enum class Outcome { CONNECTED, NOT_CONNECTED, NO_ADB }
    enum class Transport { WIFI, USB }
    enum class ServiceKind { CONNECT, PAIRING }

    /** Fixes the doctor asks the user (or the UI) to carry out. Unknown kinds from a newer script are kept as [UNKNOWN]. */
    enum class ActionKind(val wire: String) {
        PAIR("pair"),
        RESTART("restart"),
        CONNECT("connect"),
        MANUAL_CONNECT("manual_connect"),
        RECONNECT("reconnect"),
        USB_TO_WIFI("usb_to_wifi"),
        LOCAL_NETWORK("local_network"),
        FIREWALL_SETTINGS("firewall_settings"),
        NETWORK_PROFILE("network_profile"),
        ENABLE_WIRELESS_DEBUGGING("enable_wireless_debugging"),
        UNKNOWN(""),
        ;

        companion object {
            fun of(wire: String) = entries.firstOrNull { it.wire == wire && it != UNKNOWN } ?: UNKNOWN
        }
    }

    companion object {
        /** Parses one output line; returns null for anything that is not a protocol line. */
        fun parse(line: String): DoctorEvent? {
            if (!line.startsWith("@@")) return null
            val f = line.removePrefix("@@").split('\t')
            fun at(i: Int) = f.getOrElse(i) { "" }
            return when (f[0]) {
                "step" -> Step(at(1), at(2))
                "log" -> Log(levelOf(at(1)) ?: return null, at(2))
                "action" -> Action(ActionKind.of(at(1)), at(2))
                "result" -> Result(outcomeOf(at(1)) ?: return null, at(2))
                "device" -> Device(at(1), at(2), if (at(3) == "wifi") Transport.WIFI else Transport.USB, at(4))
                "service" -> Service(
                    if (at(1) == "pairing") ServiceKind.PAIRING else ServiceKind.CONNECT,
                    at(2),
                    at(3),
                    at(4) == "1",
                )
                "error" -> Error(at(1))
                else -> null
            }
        }

        private fun levelOf(s: String) = when (s) {
            "ok" -> Level.OK
            "fail" -> Level.FAIL
            "warn" -> Level.WARN
            "info" -> Level.INFO
            "fixed" -> Level.FIXED
            "next" -> Level.NEXT
            "detail" -> Level.DETAIL
            else -> null
        }

        private fun outcomeOf(s: String) = when (s) {
            "connected" -> Outcome.CONNECTED
            "not_connected" -> Outcome.NOT_CONNECTED
            "no_adb" -> Outcome.NO_ADB
            else -> null
        }
    }
}
