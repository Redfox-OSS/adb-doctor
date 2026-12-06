package com.redfox.adbdoctor.engine

import com.intellij.openapi.diagnostic.thisLogger

/** Runs [Doctor] commands on a background thread, so the panel stays responsive and can stop them. */
object DoctorEngine {

    val host: HostOs by lazy { HostOs.current() }

    /** A running command. [cancel] stops it, killing any adb call in flight. */
    class Run internal constructor(private val thread: Thread) {
        fun cancel() = thread.interrupt()
    }

    /** Runs [task]; each event goes to [onEvent] and the outcome to [onExit], both on the background thread. */
    fun start(
        name: String,
        fix: Boolean = false,
        onEvent: (DoctorEvent) -> Unit,
        onExit: (Boolean) -> Unit = {},
        task: Doctor.() -> Boolean,
    ): Run {
        val thread = Thread({
            val ok = try {
                Doctor(host, Reporter(onEvent), fix).task()
            } catch (_: InterruptedException) {
                false
            } catch (e: Exception) {
                thisLogger().warn("adb-doctor $name failed", e)
                onEvent(DoctorEvent.Log(DoctorEvent.Level.FAIL, "The doctor stopped with an error: ${e.message ?: e.javaClass.simpleName}"))
                false
            }
            onExit(ok)
        }, "adb-doctor $name").apply { isDaemon = true; start() }
        return Run(thread)
    }

    /** Runs [task] to completion and returns its events. Blocking; call off the EDT. */
    fun collect(task: Doctor.() -> Boolean): List<DoctorEvent> {
        val events = mutableListOf<DoctorEvent>()
        runCatching { Doctor(host, Reporter { events += it }).task() }
            .onFailure { thisLogger().info("adb-doctor: ${it.message}") }
        return events
    }
}
