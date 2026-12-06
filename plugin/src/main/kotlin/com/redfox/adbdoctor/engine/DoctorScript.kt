package com.redfox.adbdoctor.engine

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.thisLogger
import java.io.File
import java.nio.CharBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

/** Runs the bundled adb-doctor.sh (the same script the terminal uses) in machine mode. */
object DoctorScript {

    /** A running script. [cancel] kills it; [waitFor] blocks until it exits. */
    class Run internal constructor(private val process: Process, private val reader: Thread) {
        fun cancel() {
            process.descendants().forEach { it.destroy() }
            process.destroy()
        }

        fun waitFor(timeoutSeconds: Long = 120): Int? {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                cancel(); return null
            }
            reader.join(2_000)
            return process.exitValue()
        }
    }

    private val scriptFile: File by lazy {
        val dir = File(PathManager.getTempPath(), "adb-doctor").apply { mkdirs() }
        File(dir, "adb-doctor.sh").also { out ->
            DoctorScript::class.java.getResourceAsStream("/adbdoctor/adb-doctor.sh")!!.use {
                Files.copy(it, out.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            out.setExecutable(true)
        }
    }

    /**
     * Starts `adb-doctor.sh <args> --machine`. Each output line is handed to [onLine] on a background
     * thread; [onExit] gets the exit code. [stdin], if given, is written once and wiped (pairing code).
     */
    fun start(
        vararg args: String,
        stdin: CharArray? = null,
        onLine: (String) -> Unit,
        onExit: (Int) -> Unit = {},
    ): Run {
        val process = GeneralCommandLine("/bin/bash", scriptFile.absolutePath, *args, "--machine")
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
            .withEnvironment(environment())
            .withRedirectErrorStream(true)
            .createProcess()
        process.outputStream.use { out ->
            if (stdin != null) {
                // Encode without making a String, so the code can be wiped from memory.
                val buf = Charsets.UTF_8.encode(CharBuffer.wrap(stdin))
                val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                out.write(bytes); out.write('\n'.code); out.flush()
                bytes.fill(0)
                buf.clear(); while (buf.hasRemaining()) buf.put(0)
            }
        }
        val reader = Thread({
            try {
                process.inputStream.bufferedReader().forEachLine(onLine)
            } catch (e: Exception) {
                thisLogger().info("adb-doctor output closed: ${e.message}")
            }
            onExit(runCatching { process.waitFor() }.getOrDefault(-1))
        }, "adb-doctor ${args.firstOrNull().orEmpty()}").apply { isDaemon = true; start() }
        return Run(process, reader)
    }

    /** Runs to completion and returns its events. Blocking; call off the EDT. */
    fun collect(vararg args: String, timeoutSeconds: Long = 30): List<DoctorEvent> {
        val events = mutableListOf<DoctorEvent>()
        start(*args, onLine = { line -> DoctorEvent.parse(line)?.let { synchronized(events) { events += it } } })
            .waitFor(timeoutSeconds)
        return synchronized(events) { events.toList() }
    }

    private fun environment(): Map<String, String> {
        // Apps launched from the Dock get a minimal PATH, so add the usual SDK and Homebrew locations.
        val home = System.getProperty("user.home")
        val sdkDirs = listOfNotNull(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"), "$home/Library/Android/sdk")
            .map { "$it/platform-tools" }
        val path = (sdkDirs + (System.getenv("PATH") ?: "/usr/bin:/bin:/usr/sbin:/sbin") + "/opt/homebrew/bin")
            .joinToString(":")
        return mapOf("PATH" to path)
    }
}
