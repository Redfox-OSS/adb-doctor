package com.redfox.adbdoctor.engine

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Builds the report a user can email when the doctor can't fix their problem. It is anonymised: no user name,
 * home path, Wi-Fi name, device serial or mDNS instance name. Models, versions, LAN addresses and what each
 * check found stay in, because those are what make a report useful.
 */
object ProblemReport {

    const val EMAIL = "hello@debayan.space"
    private const val MAX_MAILTO_BODY = 6_000

    data class Context(
        val pluginVersion: String,
        val ideName: String,
        val osName: String,
        val userName: String,
        val homeDir: String,
    )

    fun build(
        context: Context,
        report: DoctorReport?,
        devices: List<DoctorEvent.Device>,
        services: List<DoctorEvent.Service>,
        whatHappened: String,
    ): String {
        val raw = buildString {
            appendLine("What happened:")
            appendLine(whatHappened.trim().ifEmpty { "(not described)" })
            appendLine()
            appendLine("ADB Wi-Fi Doctor ${context.pluginVersion} · ${context.ideName} · ${context.osName}")
            report?.result?.let { appendLine("Result: ${it.outcome.name.lowercase()}: ${it.text}") } ?: appendLine("Result: doctor not run")
            appendLine()
            appendLine("Devices:")
            if (devices.isEmpty() && services.isEmpty()) appendLine("  none")
            devices.forEach { appendLine("  ${it.serial}  ${it.state}  ${it.transport.name.lowercase()}  ${it.model}") }
            services.forEach { appendLine("  [${it.kind.name.lowercase()}] ${it.name}  ${it.address}${if (it.connected) "  connected" else ""}") }
            report?.steps?.filter { it.status != StepStatus.PENDING }?.forEach { s ->
                appendLine()
                appendLine("${s.title}: ${s.status.name.lowercase()}")
                s.logs.forEach { appendLine("  ${it.level.name.lowercase().padEnd(6)} ${it.text}") }
            }
        }
        return anonymise(raw, context.userName, context.homeDir)
    }

    /** Strips what could identify the person or their devices. */
    fun anonymise(text: String, userName: String, homeDir: String): String {
        var out = text
        val serials = LinkedHashMap<String, String>()
        fun alias(serial: String) = serials.getOrPut(serial) { "<device-${serials.size + 1}>" }

        if (homeDir.isNotBlank()) out = out.replace(homeDir, "~")
        // mDNS instance names embed the device serial: adb-<SERIAL>-<suffix>
        out = Regex("""adb-([A-Za-z0-9]{6,})-[A-Za-z0-9]+""").replace(out) { "adb-" + alias(it.groupValues[1]) }
        // USB serials as the first column of a device line
        out = Regex("""(?m)^(\s+)([A-Za-z0-9]{8,})(\s+(device|offline|unauthorized)\s+usb)""").replace(out) {
            it.groupValues[1] + alias(it.groupValues[2]) + it.groupValues[3]
        }
        out = Regex("""(Wi-Fi network: )[^(\n]*""").replace(out) { it.groupValues[1] + "<redacted> " }
        if (userName.length >= 3) out = out.replace(Regex("""\b${Regex.escape(userName)}\b"""), "<user>")
        return out
    }

    fun mailto(body: String): String {
        val trimmed = if (body.length > MAX_MAILTO_BODY) body.take(MAX_MAILTO_BODY) + "\n… (trimmed; paste the full report from the clipboard)" else body
        fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20")
        return "mailto:$EMAIL?subject=${enc("ADB Wi-Fi Doctor: problem report")}&body=${enc(trimmed)}"
    }
}
