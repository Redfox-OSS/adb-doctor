package com.redfox.adbdoctor

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.execution.process.ColoredProcessHandler
import com.intellij.openapi.application.PathManager
import java.io.File
import java.nio.CharBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Runs the bundled adb-doctor.sh, the same script the terminal uses. */
object DoctorScript {

    data class Service(val kind: String, val name: String, val address: String)

    private val scriptFile: File by lazy {
        val dir = File(PathManager.getTempPath(), "adb-doctor").apply { mkdirs() }
        File(dir, "adb-doctor.sh").also { out ->
            DoctorScript::class.java.getResourceAsStream("/adbdoctor/adb-doctor.sh")!!.use {
                Files.copy(it, out.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            out.setExecutable(true)
        }
    }

    fun commandLine(vararg args: String, color: Boolean = true): GeneralCommandLine =
        GeneralCommandLine("/bin/bash", scriptFile.absolutePath, *args)
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
            .withEnvironment(buildEnv(color))
            .withCharset(Charsets.UTF_8)

    /** Starts the script for streaming into a console. [stdin], if given, is written once and closed. */
    fun start(vararg args: String, stdin: CharArray? = null): ColoredProcessHandler {
        val handler = ColoredProcessHandler(commandLine(*args))
        handler.processInput.use { out ->
            if (stdin != null) {
                // Encode without making a String, so the code can be wiped from memory.
                val buf = Charsets.UTF_8.encode(CharBuffer.wrap(stdin))
                val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                out.write(bytes); out.write('\n'.code); out.flush()
                bytes.fill(0); buf.clear(); while (buf.hasRemaining()) buf.put(0)
            }
        }
        return handler
    }

    /** Lists what adb's mDNS discovery currently sees. Blocking; call off the EDT. */
    fun services(): List<Service> {
        val result = CapturingProcessHandler(commandLine("services", color = false)).runProcess(15_000)
        return result.stdout.lines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size >= 3) Service(parts[0], parts[1], parts[2]) else null
        }
    }

    private fun buildEnv(color: Boolean): Map<String, String> {
        // Apps launched from the Dock get a minimal PATH, so add the usual SDK locations.
        val home = System.getProperty("user.home")
        val sdkDirs = listOfNotNull(
            System.getenv("ANDROID_HOME"),
            System.getenv("ANDROID_SDK_ROOT"),
            "$home/Library/Android/sdk",
        ).map { "$it/platform-tools" }
        val path = (sdkDirs + (System.getenv("PATH") ?: "/usr/bin:/bin:/usr/sbin:/sbin"))
            .plus("/opt/homebrew/bin").joinToString(":")
        return buildMap {
            put("PATH", path)
            if (color) put("ADB_DOCTOR_COLOR", "1")
        }
    }
}
