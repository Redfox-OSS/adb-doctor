package com.redfox.adbdoctor.engine

import com.redfox.adbdoctor.engine.DoctorEvent.ActionKind
import com.redfox.adbdoctor.engine.DoctorEvent.Level

enum class StepStatus { PENDING, RUNNING, OK, INFO, WARN, FAIL, FIXED, SKIPPED }

data class StepState(
    val id: String,
    val title: String,
    val status: StepStatus = StepStatus.PENDING,
    val logs: List<DoctorEvent.Log> = emptyList(),
    val actions: List<DoctorEvent.Action> = emptyList(),
) {
    /** The line to show when the step is collapsed: the first problem, else the last thing it found. */
    val headline: String
        get() = when (status) {
            StepStatus.FIXED -> logs.lastOrNull { it.level == Level.FIXED }?.text
            StepStatus.FAIL -> logs.lastOrNull { it.level == Level.FAIL }?.text
            StepStatus.WARN -> logs.firstOrNull { it.level == Level.WARN }?.text
            else -> logs.lastOrNull { it.level == Level.OK || it.level == Level.INFO }?.text
        } ?: StepCatalog.describe(id)

    /** What the user should do next, if anything. */
    val hints: List<String> get() = logs.filter { it.level == Level.NEXT }.map { it.text }
}

/** Folds doctor events into per-step state. Pure, so it can be unit-tested without an IDE. */
class DoctorReport {
    private val stepMap = LinkedHashMap<String, StepState>().apply {
        StepCatalog.steps.forEach { put(it.id, StepState(it.id, it.title)) }
    }
    private var current: String? = null

    var result: DoctorEvent.Result? = null
        private set

    val steps: List<StepState> get() = stepMap.values.toList()

    /** Actions across all steps, de-duplicated, in the order they were raised. */
    val actions: List<DoctorEvent.Action>
        get() = steps.flatMap { it.actions }.distinct().filter { it.kind != ActionKind.UNKNOWN }

    fun apply(event: DoctorEvent) {
        when (event) {
            is DoctorEvent.Step -> {
                finishCurrent()
                current = event.id
                val existing = stepMap[event.id] ?: StepState(event.id, event.title)
                stepMap[event.id] = existing.copy(title = event.title, status = StepStatus.RUNNING)
            }
            is DoctorEvent.Log -> update { it.copy(logs = it.logs + event) }
            is DoctorEvent.Action -> update { if (event in it.actions) it else it.copy(actions = it.actions + event) }
            is DoctorEvent.Result -> {
                finishCurrent()
                result = event
                stepMap.replaceAll { _, s -> if (s.status == StepStatus.PENDING) s.copy(status = StepStatus.SKIPPED) else s }
            }
            else -> Unit
        }
    }

    /** Marks the run as stopped early (cancelled or crashed): the running step keeps what it found. */
    fun abort() {
        finishCurrent()
    }

    private fun update(block: (StepState) -> StepState) {
        val id = current ?: return
        stepMap[id]?.let { stepMap[id] = block(it) }
    }

    private fun finishCurrent() {
        val id = current ?: return
        stepMap[id]?.let { stepMap[id] = it.copy(status = statusOf(it.logs)) }
        current = null
    }

    companion object {
        /** A failure followed by a fix counts as fixed; anything failing after the last fix still fails. */
        fun statusOf(logs: List<DoctorEvent.Log>): StepStatus {
            val lastFixed = logs.indexOfLast { it.level == Level.FIXED }
            val after = if (lastFixed >= 0) logs.drop(lastFixed + 1) else logs
            return when {
                after.any { it.level == Level.FAIL } -> StepStatus.FAIL
                lastFixed >= 0 -> StepStatus.FIXED
                logs.any { it.level == Level.WARN } -> StepStatus.WARN
                logs.any { it.level == Level.OK } -> StepStatus.OK
                else -> StepStatus.INFO
            }
        }
    }
}

/** The checks, in the order the script runs them. Steps a run never reaches show as skipped. */
object StepCatalog {
    data class Entry(val id: String, val title: String, val description: String)

    val steps = listOf(
        Entry("adb", "adb binary", "Finds adb and checks its version"),
        Entry("server", "adb server", "Checks the adb server answers"),
        Entry("devices", "Devices adb already knows", "Connected, offline or unauthorized devices"),
        Entry("discovery", "Wi-Fi discovery (mDNS)", "Looks for phones advertising wireless debugging"),
        Entry("connect", "Connect", "Connects to every advertised phone"),
        Entry("pairing", "Pairing", "Detects a lost pairing"),
        Entry("network", "Network", "Subnet, VPN and firewall"),
        Entry("permission", "macOS Local Network permission", "Android Studio needs it to reach the phone"),
        Entry("router", "Router", "Client isolation"),
        Entry("usb", "USB fallback", "Switches a USB phone to Wi-Fi"),
    )

    fun describe(id: String) = steps.firstOrNull { it.id == id }?.description.orEmpty()
}
