package com.redfox.adbdoctor.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.CharBuffer
import java.util.concurrent.TimeUnit

/** The adb commands the doctor needs. A fake stands in for it in tests. */
interface Adb {
    val path: String

    /** Runs `adb <args>` and returns stdout and stderr together. [stdin] is written once, then wiped. */
    fun run(vararg args: String, timeoutSeconds: Long = 10, stdin: CharArray? = null): Output

    data class Output(val text: String, val exitCode: Int, val timedOut: Boolean = false)
}

class AdbProcess(override val path: String) : Adb {
    override fun run(vararg args: String, timeoutSeconds: Long, stdin: CharArray?): Adb.Output =
        Shell.run(listOf(path) + args, timeoutSeconds, stdin)

    companion object {
        /** ADB_PATH, then PATH, then the SDK locations. Null when adb isn't installed. */
        fun find(host: HostOs, env: Map<String, String> = System.getenv()): AdbProcess? = candidates(host, env)
            .firstOrNull { it.isFile && it.canExecute() }
            ?.let { AdbProcess(it.absolutePath) }

        fun candidates(host: HostOs, env: Map<String, String>): List<File> {
            val exe = host.adbExecutable
            val fromPath = env["PATH"].orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() }.map { File(it, exe) }
            val sdks = listOfNotNull(env["ANDROID_HOME"], env["ANDROID_SDK_ROOT"]).map { File(it) } + host.defaultSdkDirs
            return listOfNotNull(env["ADB_PATH"]?.takeIf { it.isNotBlank() }?.let(::File)) +
                fromPath +
                sdks.map { File(File(it, "platform-tools"), exe) }
        }
    }
}

/** Runs other programs with a timeout. Output is stdout and stderr together. */
object Shell {
    fun run(command: List<String>, timeoutSeconds: Long = 10, stdin: CharArray? = null): Adb.Output {
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (e: Exception) {
            return Adb.Output(e.message.orEmpty(), -1)
        }
        try {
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
        } catch (_: Exception) {
            // The program exited before reading stdin; its output says why.
        }
        val collected = ByteArrayOutputStream()
        val reader = Thread({ runCatching { process.inputStream.copyTo(collected) } }, "adb-doctor output").apply {
            isDaemon = true; start()
        }
        try {
            val done = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!done) process.destroyForcibly()
            // `adb start-server` leaves a daemon holding the pipe open, so don't wait for EOF forever.
            reader.join(if (done) 1_000 else 200)
            return Adb.Output(collected.toString(Charsets.UTF_8), if (done) process.exitValue() else -1, !done)
        } catch (e: InterruptedException) {
            process.destroyForcibly()
            throw e
        }
    }

    /** Starts a program that runs until stopped (dns-sd -B), lets it run for [seconds], and returns its output. */
    fun runFor(command: List<String>, seconds: Double): String {
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (_: Exception) {
            return ""
        }
        val collected = ByteArrayOutputStream()
        val reader = Thread({ runCatching { process.inputStream.copyTo(collected) } }, "adb-doctor output").apply {
            isDaemon = true; start()
        }
        try {
            process.waitFor((seconds * 1000).toLong(), TimeUnit.MILLISECONDS)
        } finally {
            process.destroyForcibly()
        }
        reader.join(500)
        return collected.toString(Charsets.UTF_8)
    }

    /** Finds a program on PATH (or one of [extraDirs]); null when it isn't installed. */
    fun which(name: String, extraDirs: List<String> = emptyList()): String? =
        (System.getenv("PATH").orEmpty().split(File.pathSeparatorChar) + extraDirs)
            .filter { it.isNotBlank() }
            .map { File(it, name) }
            .firstOrNull { it.isFile && it.canExecute() }
            ?.absolutePath
}
