package com.redfox.adbdoctor.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.PopupStep
import com.intellij.openapi.ui.popup.util.BaseListPopupStep
import com.intellij.ui.TitledSeparator
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.panels.VerticalLayout
import com.intellij.util.ui.JBFont
import com.intellij.util.ui.JBUI
import com.redfox.adbdoctor.engine.DoctorEvent
import com.redfox.adbdoctor.engine.DoctorEvent.ActionKind
import com.redfox.adbdoctor.engine.DoctorEvent.Level
import com.redfox.adbdoctor.engine.DoctorEvent.Outcome
import com.redfox.adbdoctor.engine.DoctorReport
import com.redfox.adbdoctor.engine.DoctorScript
import com.redfox.adbdoctor.engine.ProblemReport
import com.redfox.adbdoctor.engine.StepState
import com.redfox.adbdoctor.engine.StepStatus
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Rectangle
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.Scrollable
import javax.swing.SwingConstants
import javax.swing.Timer

/**
 * The ADB Wi-Fi Doctor side panel: one button that diagnoses and fixes, the checks as a live checklist,
 * the fixes only the user can do, and every device that is connected or can be connected.
 */
class DoctorPanel(private val project: Project) : JPanel(BorderLayout()), Disposable {

    // ---------- state (EDT only) ----------
    private var report = DoctorReport()
    private var hasRun = false
    private var fixMode = true
    private var run: DoctorScript.Run? = null
    private var busy: String? = null
    private var activity: List<DoctorEvent.Log> = emptyList()
    private var devices: List<DoctorEvent.Device> = emptyList()
    private var services: List<DoctorEvent.Service> = emptyList()
    private var devicesError: String? = null
    private var devicesLoaded = false
    private val expanded = mutableSetOf<String>()
    private val refreshing = AtomicBoolean(false)

    // ---------- views ----------
    private val content = ScrollableColumn()
    private val headerView = JPanel(VerticalLayout(JBUI.scale(6)))
    private val fixesView = JPanel(VerticalLayout(JBUI.scale(8)))
    private val pairCard: PairCard = PairCard(onPair = ::pair, onCancel = ::closePairing)
    private val devicesView = JPanel(VerticalLayout(JBUI.scale(2)))
    private val stepsView = JPanel(VerticalLayout(JBUI.scale(2)))
    private val runButton = JButton("Run Doctor").apply {
        putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, true)
        toolTipText = "Finds why the phone won't connect and fixes what it can (may restart the adb server)"
        addActionListener { runDoctor(fix = true) }
    }
    private val checkButton = JButton("Check Only").apply {
        toolTipText = "Runs every check without changing anything"
        addActionListener { runDoctor(fix = false) }
    }
    private val stopButton = JButton("Stop").apply { addActionListener { cancelRun() } }
    private val pollTimer = Timer(POLL_MS) { if (isShowing) refreshDevices() }

    init {
        listOf(headerView, fixesView, devicesView, stepsView).forEach { it.isOpaque = false }
        pairCard.isVisible = false
        content.border = JBUI.Borders.empty(10, 12)
        content.add(headerView)
        content.add(gap(6))
        content.add(fixesView)
        content.add(pairCard)
        content.add(section("Devices", link("Connect by IP…") { connectByIp("") }))
        content.add(devicesView)
        content.add(section("Checks", link("Copy report") { copyReport() }))
        content.add(stepsView)
        content.add(
            JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                border = JBUI.Borders.emptyTop(16)
                add(link("Report a problem…") { reportProblem() })
            },
        )
        add(JBScrollPane(content).apply { border = JBUI.Borders.empty(); viewportBorder = null }, BorderLayout.CENTER)
        renderAll()
        pollTimer.initialDelay = 0
        pollTimer.start()
    }

    // ---------- public entry points (Tools menu) ----------

    fun runDoctor(fix: Boolean) {
        if (run != null || busy != null || !SystemInfo.isMac) return
        report = DoctorReport()
        hasRun = true
        fixMode = fix
        activity = emptyList()
        expanded.clear()
        busy = if (fix) "Diagnosing and fixing…" else "Checking…"
        renderAll()
        val args = if (fix) arrayOf("diagnose", "--fix") else arrayOf("diagnose")
        run = DoctorScript.start(*args, onLine = { line ->
            val event = DoctorEvent.parse(line) ?: return@start
            onEdt { report.apply(event); renderSteps(); renderFixes(); renderHeader() }
        }, onExit = {
            onEdt {
                report.abort()
                run = null
                busy = null
                renderAll()
                refreshDevices()
                if (report.result?.outcome == Outcome.CONNECTED && report.actions.none { it.kind == ActionKind.PAIR }) {
                    pairCard.isVisible = false
                }
                if (!maybeOpenPairing()) scrollIntoView(headerView)
            }
        })
    }

    private fun closePairing() {
        pairCard.isVisible = false
        revalidateAll()
    }

    fun openPairing(suggested: String = "") {
        val address = suggested.ifBlank { services.firstOrNull { it.kind == DoctorEvent.ServiceKind.PAIRING }?.address.orEmpty() }
        pairCard.isVisible = true
        pairCard.open(address)
        revalidateAll()
        scrollIntoView(pairCard)
    }

    fun reportProblem() {
        val context = ProblemReport.Context(
            pluginVersion = DoctorPanel::class.java.getResource("/adbdoctor/version.txt")?.readText()?.trim() ?: "?",
            ideName = ApplicationInfo.getInstance().fullApplicationName,
            osName = "${SystemInfo.OS_NAME} ${SystemInfo.OS_VERSION}",
            userName = System.getProperty("user.name").orEmpty(),
            homeDir = System.getProperty("user.home").orEmpty(),
        )
        val snapshot = report.takeIf { hasRun }
        ReportDialog(project) { what -> ProblemReport.build(context, snapshot, devices, services, what) }.show()
    }

    fun restartServer() {
        val ok = Messages.showOkCancelDialog(
            project,
            "Restarting the adb server drops every adb connection on this Mac for a moment, including running debug sessions and installs.",
            "Restart adb Server",
            "Restart",
            Messages.getCancelButton(),
            Messages.getWarningIcon(),
        )
        if (ok == Messages.OK) command("Restarting the adb server…", "restart") { success -> if (success) runDoctor(fix = true) }
    }

    fun connectByIp(prefix: String) {
        val target = Messages.showInputDialog(
            project,
            "The IP address & port on the phone's Wireless debugging screen (not the pairing port):",
            "Connect by IP",
            null,
            prefix,
            object : com.intellij.openapi.ui.InputValidator {
                override fun checkInput(input: String?) = input?.trim()?.matches(HOST_PORT) == true
                override fun canClose(input: String?) = checkInput(input)
            },
        ) ?: return
        connect(target.trim())
    }

    // ---------- commands ----------

    private fun disconnect(d: DoctorEvent.Device) {
        val ok = Messages.showOkCancelDialog(
            project,
            "Disconnect ${displayName(d)}? Running apps, debug sessions and installs on it stop.",
            "Disconnect",
            "Disconnect",
            Messages.getCancelButton(),
            Messages.getQuestionIcon(),
        )
        if (ok == Messages.OK) command("Disconnecting…", "disconnect", d.serial) {}
    }

    private fun connect(address: String) = command("Connecting to $address…", "connect", address) { success ->
        if (success) runDoctor(fix = true) else if (activity.any { it.text.contains("pairing is lost") }) openPairing()
    }

    private fun pair(hostPort: String, code: CharArray) {
        command("Pairing with $hostPort…", "pair", hostPort, stdin = code) { success ->
            if (success) {
                pairCard.isVisible = false
                runDoctor(fix = true)
            } else {
                pairCard.setBusy(false)
                pairCard.showError(activity.lastOrNull { it.level == Level.FAIL }?.text ?: "Pairing failed")
            }
        }
        code.fill(' ')
    }

    /** Runs a one-off script command, shows its output under the header, then calls [then] on the EDT. */
    private fun command(label: String, vararg args: String, stdin: CharArray? = null, then: (Boolean) -> Unit) {
        if (run != null || busy != null) return
        busy = label
        activity = emptyList()
        renderAll()
        run = DoctorScript.start(*args, stdin = stdin, onLine = { line ->
            val event = DoctorEvent.parse(line) as? DoctorEvent.Log ?: return@start
            onEdt { activity = activity + event; renderHeader() }
        }, onExit = { code ->
            onEdt {
                run = null
                busy = null
                renderAll()
                refreshDevices()
                then(code == 0)
            }
        })
    }

    private fun cancelRun() {
        run?.cancel()
    }

    private fun refreshDevices() {
        if (run != null || !SystemInfo.isMac || !refreshing.compareAndSet(false, true)) return
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val events = DoctorScript.collect("devices", timeoutSeconds = 20)
                onEdt {
                    devicesLoaded = true
                    devicesError = events.filterIsInstance<DoctorEvent.Error>().firstOrNull()?.text
                    val newDevices = events.filterIsInstance<DoctorEvent.Device>()
                    val newServices = events.filterIsInstance<DoctorEvent.Service>()
                    if (newDevices != devices || newServices != services) {
                        devices = newDevices
                        services = newServices
                        renderDevices()
                        renderHeader()
                        services.firstOrNull { it.kind == DoctorEvent.ServiceKind.PAIRING }?.let { pairCard.offerAddress(it.address) }
                        revalidateAll()
                    } else if (!devicesView.isValid || devicesView.componentCount == 0) {
                        renderDevices()
                    }
                }
            } finally {
                refreshing.set(false)
            }
        }
    }

    /** After a run that found a lost pairing, open the pairing form straight away. */
    private fun maybeOpenPairing(): Boolean {
        val pair = report.actions.firstOrNull { it.kind == ActionKind.PAIR } ?: return false
        if (!pairCard.isVisible) openPairing(pair.arg)
        return true
    }

    // ---------- rendering ----------

    private fun renderAll() {
        renderHeader()
        renderFixes()
        renderDevices()
        renderSteps()
    }

    private fun renderHeader() {
        headerView.removeAll()
        val wifiDevices = devices.filter { it.transport == DoctorEvent.Transport.WIFI && it.state == "device" }
        val result = report.result
        val (icon, title, subtitle) = when {
            !SystemInfo.isMac -> Triple(DoctorIcons.of(StepStatus.WARN), "macOS only for now", "The checks use macOS tools (dns-sd, ipconfig, scutil). Windows and Linux support is planned.")
            busy != null -> Triple(DoctorIcons.of(StepStatus.RUNNING), busy!!, runningStepText())
            result?.outcome == Outcome.CONNECTED -> Triple(DoctorIcons.of(StepStatus.OK), "Connected", result.text)
            result?.outcome == Outcome.NO_ADB -> Triple(DoctorIcons.of(StepStatus.FAIL), "adb is not installed", "Install Platform Tools from Settings › Languages & Frameworks › Android SDK › SDK Tools.")
            result != null -> Triple(DoctorIcons.of(StepStatus.FAIL), "Not connected", result.text)
            hasRun -> Triple(DoctorIcons.of(StepStatus.WARN), "Stopped", "The doctor was stopped before it finished.")
            wifiDevices.isNotEmpty() -> Triple(DoctorIcons.of(StepStatus.OK), "Connected over Wi-Fi", wifiDevices.joinToString { displayName(it) } + ". If something still looks wrong, run the doctor.")
            else -> Triple(DoctorIcons.Wifi, "Phone not connecting?", "Run the doctor. It finds the cause, fixes what it can, and tells you the one thing to do on the phone if it can't.")
        }
        headerView.add(JBLabel(title, icon, SwingConstants.LEFT).apply { font = JBFont.h3().asBold(); iconTextGap = JBUI.scale(8) })
        headerView.add(wrappingText(subtitle, JBFont.regular(), DoctorColors.secondary))
        headerView.add(
            JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                if (!SystemInfo.isMac) {
                    add(link("Report a problem…") { reportProblem() })
                } else if (busy != null) {
                    add(stopButton)
                } else {
                    add(runButton)
                    add(javax.swing.Box.createHorizontalStrut(JBUI.scale(6)))
                    add(checkButton)
                    add(javax.swing.Box.createHorizontalStrut(JBUI.scale(6)))
                    add(moreButton())
                }
            },
        )
        if (result != null && result.outcome != Outcome.CONNECTED && busy == null) {
            headerView.add(link("Still stuck? Report a problem…") { reportProblem() })
        }
        if (activity.isNotEmpty()) {
            val box = JPanel(VerticalLayout(JBUI.scale(2))).apply { isOpaque = false }
            activity.filter { it.level != Level.DETAIL }.forEach { box.add(logLine(it)) }
            headerView.add(box)
        }
        revalidateAll()
    }

    private fun runningStepText(): String {
        val step = report.steps.firstOrNull { it.status == StepStatus.RUNNING } ?: return "Starting…"
        return "Checking ${step.title.lowercase()}…"
    }

    private fun renderFixes() {
        fixesView.removeAll()
        val actions = report.actions.filter { it.kind != ActionKind.UNKNOWN }
        if (actions.isEmpty() || busy != null) {
            fixesView.isVisible = false
            return
        }
        fixesView.isVisible = true
        fixesView.border = JBUI.Borders.compound(
            com.intellij.ui.IdeBorderFactory.createRoundedBorder(),
            JBUI.Borders.empty(10),
        )
        fixesView.add(boldLabel(if (fixMode) "Needs you" else "Suggested fixes"))
        actions.forEach { fixesView.add(fixRow(it)) }
        revalidateAll()
    }

    private fun fixRow(action: DoctorEvent.Action): JComponent {
        val (text, button) = when (action.kind) {
            ActionKind.PAIR -> "The phone no longer trusts this Mac. Pair again with the code on the phone." to
                JButton("Pair…").apply { addActionListener { openPairing(action.arg) } }
            ActionKind.RESTART -> "Restart the adb server to refresh discovery." to
                JButton("Restart adb").apply { addActionListener { restartServer() } }
            ActionKind.CONNECT -> "Connect to ${action.arg}." to
                JButton("Connect").apply { addActionListener { connect(action.arg) } }
            ActionKind.MANUAL_CONNECT -> "If Wireless debugging is on, connect by the IP:port shown on that screen (some routers block discovery)." to
                JButton("Connect by IP…").apply { addActionListener { connectByIp(action.arg) } }
            ActionKind.RECONNECT -> "Reconnect ${action.arg}, which is offline." to
                JButton("Fix").apply { addActionListener { runDoctor(fix = true) } }
            ActionKind.USB_TO_WIFI -> "A phone is plugged in by USB. Switch it to Wi-Fi." to
                JButton("Switch to Wi-Fi").apply { addActionListener { command("Switching to Wi-Fi…", "usb-to-wifi") { if (it) runDoctor(fix = true) } } }
            ActionKind.LOCAL_NETWORK -> "Allow Android Studio under Privacy & Security › Local Network (macOS blocks LAN access per app)." to
                JButton("Open Settings").apply { addActionListener { BrowserUtil.browse(LOCAL_NETWORK_URL) } }
            ActionKind.FIREWALL_SETTINGS -> "Turn off 'Block all incoming connections' in the macOS firewall." to
                JButton("Open Settings").apply { addActionListener { BrowserUtil.browse(FIREWALL_URL) } }
            ActionKind.ENABLE_WIRELESS_DEBUGGING -> "On the phone: Developer options › Wireless debugging. Turn it on (or off and on) and keep the phone on the same Wi-Fi." to
                JButton("Run Again").apply { addActionListener { runDoctor(fix = true) } }
            ActionKind.UNKNOWN -> return JPanel()
        }
        return JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            add(wrappingText(text), BorderLayout.CENTER)
            add(JPanel(BorderLayout()).apply { isOpaque = false; add(button, BorderLayout.NORTH) }, BorderLayout.EAST)
        }
    }

    private fun renderDevices() {
        devicesView.removeAll()
        val rows = mutableListOf<JComponent>()
        devices.forEach { d ->
            val service = services.firstOrNull { it.kind == DoctorEvent.ServiceKind.CONNECT && (d.serial.startsWith(it.name + ".") || d.serial == it.address) }
            rows += deviceRow(d, service?.address)
        }
        services.filter { it.kind == DoctorEvent.ServiceKind.CONNECT && !it.connected }
            .filter { s -> devices.none { it.serial.startsWith(s.name + ".") || it.serial == s.address } }
            .forEach { rows += serviceRow(it) }
        services.filter { it.kind == DoctorEvent.ServiceKind.PAIRING }.forEach { rows += pairingRow(it) }

        when {
            rows.isNotEmpty() -> rows.forEach { devicesView.add(it) }
            !devicesLoaded -> devicesView.add(secondaryText("Looking for devices…"))
            devicesError != null -> devicesView.add(wrappingText("adb is not answering ($devicesError). Run the doctor.", color = DoctorColors.error))
            else -> devicesView.add(
                secondaryText(
                    "No phones found. On the phone turn on Developer options › Wireless debugging, " +
                        "on the same Wi-Fi as this Mac. It appears here within a few seconds.",
                ),
            )
        }
        revalidateAll()
    }

    private fun deviceRow(d: DoctorEvent.Device, address: String?): JComponent {
        val wifi = d.transport == DoctorEvent.Transport.WIFI
        val (stateText, color) = when (d.state) {
            "device" -> "Connected" to DoctorColors.ok
            "offline" -> "Offline" to DoctorColors.warning
            "unauthorized" -> "Not authorized on the phone" to DoctorColors.error
            else -> d.state to DoctorColors.secondary
        }
        val detail = listOfNotNull(if (wifi) "Wi-Fi" else "USB", address ?: d.serial.takeIf { !wifi || !it.startsWith("adb-") }).joinToString(" · ")
        val button: JComponent? = when {
            d.state == "offline" -> JButton("Reconnect").apply { addActionListener { runDoctor(fix = true) } }
            d.state == "unauthorized" && wifi -> JButton("Pair…").apply { addActionListener { openPairing() } }
            wifi && d.state == "device" -> link("Disconnect") { disconnect(d) }
            !wifi && d.state == "device" -> link("Switch to Wi-Fi") { command("Switching to Wi-Fi…", "usb-to-wifi") { if (it) runDoctor(fix = true) } }
            else -> null
        }
        return itemRow(if (wifi) DoctorIcons.Wifi else DoctorIcons.Usb, displayName(d), detail, stateText, color, button)
    }

    private fun serviceRow(s: DoctorEvent.Service): JComponent = itemRow(
        DoctorIcons.Wifi,
        serialOf(s.name),
        "Wi-Fi · ${s.address}",
        "Available",
        DoctorColors.secondary,
        JButton("Connect").apply { addActionListener { connect(s.address) } },
    )

    private fun pairingRow(s: DoctorEvent.Service): JComponent = itemRow(
        AllIcons.General.User,
        "Pairing screen open",
        "Wi-Fi · ${s.address}",
        "Ready to pair",
        DoctorColors.secondary,
        JButton("Pair…").apply { addActionListener { openPairing(s.address) } },
    )

    private fun itemRow(icon: javax.swing.Icon, name: String, detail: String, state: String, stateColor: java.awt.Color, action: JComponent?): JComponent {
        val text = JPanel(VerticalLayout(0)).apply {
            isOpaque = false
            add(JBLabel(name).apply { font = JBFont.regular().asBold() })
            add(JBLabel("$state  ·  $detail").apply { foreground = stateColor; font = JBFont.small() })
        }
        return JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.empty(4, 0)
            add(JBLabel(icon).apply { verticalAlignment = SwingConstants.TOP; border = JBUI.Borders.emptyTop(2) }, BorderLayout.WEST)
            add(text, BorderLayout.CENTER)
            action?.let { add(JPanel(BorderLayout()).apply { isOpaque = false; add(it, BorderLayout.NORTH) }, BorderLayout.EAST) }
        }
    }

    private fun renderSteps() {
        stepsView.removeAll()
        if (!hasRun) {
            stepsView.add(secondaryText("The doctor runs these checks in order and stops at the first one that gets the phone connected."))
        }
        report.steps.forEach { stepsView.add(stepRow(it)) }
        revalidateAll()
    }

    private fun stepRow(step: StepState): JComponent {
        val problem = step.status == StepStatus.FAIL || step.status == StepStatus.WARN
        val open = step.id in expanded
        val body = JPanel(VerticalLayout(JBUI.scale(2))).apply { isOpaque = false }
        val titleLabel = JBLabel(step.title).apply {
            font = JBFont.regular().asBold()
            if (step.status == StepStatus.PENDING || step.status == StepStatus.SKIPPED) foreground = DoctorColors.secondary
        }
        val badge = when (step.status) {
            StepStatus.FIXED -> JBLabel("Fixed").apply { foreground = DoctorColors.ok; font = JBFont.small().asBold() }
            StepStatus.SKIPPED -> JBLabel(if (report.result?.outcome == Outcome.CONNECTED) "Not needed" else "Skipped").apply {
                foreground = DoctorColors.secondary; font = JBFont.small()
            }
            else -> null
        }
        body.add(
            JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                add(titleLabel)
                badge?.let { add(javax.swing.Box.createHorizontalStrut(JBUI.scale(6))); add(it) }
            },
        )
        if (step.status != StepStatus.PENDING && step.status != StepStatus.SKIPPED) {
            body.add(wrappingText(step.headline, JBFont.small(), if (problem) null else DoctorColors.secondary))
        }
        if (open) {
            step.logs.filter { it.level != Level.NEXT && it.text != step.headline }.forEach { body.add(logLine(it)) }
        }
        step.hints.takeIf { problem }?.forEach { hint ->
            body.add(wrappingText("→ $hint", JBFont.small().asBold()))
        }
        val row = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.empty(4, 0)
            add(JBLabel(DoctorIcons.of(step.status)).apply { verticalAlignment = SwingConstants.TOP; border = JBUI.Borders.emptyTop(1) }, BorderLayout.WEST)
            add(body, BorderLayout.CENTER)
            if (step.logs.isNotEmpty()) {
                val toggle = JBLabel(if (open) AllIcons.General.ArrowDown else AllIcons.General.ArrowRight).apply {
                    verticalAlignment = SwingConstants.TOP
                    cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    toolTipText = if (open) "Hide details" else "Show details"
                }
                add(toggle, BorderLayout.EAST)
                val listener = object : MouseAdapter() {
                    override fun mouseClicked(e: MouseEvent) = toggle(step.id, open)
                }
                toggle.addMouseListener(listener)
                titleLabel.addMouseListener(listener)
                titleLabel.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            }
        }
        return row
    }

    private fun toggle(id: String, open: Boolean) {
        if (open) expanded -= id else expanded += id
        renderSteps()
    }

    private fun logLine(log: DoctorEvent.Log): JComponent {
        val (prefix, color) = when (log.level) {
            Level.OK -> "✓ " to DoctorColors.ok
            Level.FIXED -> "✓ " to DoctorColors.ok
            Level.FAIL -> "✗ " to DoctorColors.error
            Level.WARN -> "! " to DoctorColors.warning
            Level.NEXT -> "→ " to null
            Level.DETAIL -> "    " to DoctorColors.secondary
            Level.INFO -> "· " to DoctorColors.secondary
        }
        return wrappingText(prefix + log.text, JBFont.small(), color)
    }

    private fun moreButton(): JComponent {
        val button = JButton(AllIcons.Actions.More).apply { toolTipText = "More fixes" }
        button.preferredSize = Dimension(JBUI.scale(30), runButton.preferredSize.height)
        val items = linkedMapOf<String, () -> Unit>(
            "Pair with code…" to { openPairing() },
            "Connect by IP…" to { connectByIp("") },
            "Restart adb server…" to { restartServer() },
            "Switch USB phone to Wi-Fi" to { command("Switching to Wi-Fi…", "usb-to-wifi") { if (it) runDoctor(fix = true) } },
            "Open Local Network settings" to { BrowserUtil.browse(LOCAL_NETWORK_URL) },
            "Copy report" to { copyReport() },
            "Report a problem…" to { reportProblem() },
        )
        button.addActionListener {
            val step = object : BaseListPopupStep<String>(null, items.keys.toList()) {
                override fun onChosen(selectedValue: String, finalChoice: Boolean): PopupStep<*>? {
                    doFinalStep { items[selectedValue]?.invoke() }
                    return PopupStep.FINAL_CHOICE
                }
            }
            JBPopupFactory.getInstance().createListPopup(step).show(RelativePoint.getSouthWestOf(button))
        }
        return button
    }

    private fun copyReport() {
        val text = buildString {
            appendLine("ADB Wi-Fi Doctor report")
            report.result?.let { appendLine("Result: ${it.outcome.name.lowercase()}: ${it.text}") }
            appendLine()
            appendLine("Devices:")
            if (devices.isEmpty() && services.isEmpty()) appendLine("  none")
            devices.forEach { appendLine("  ${it.serial}  ${it.state}  ${it.transport.name.lowercase()}  ${it.model}") }
            services.forEach { appendLine("  [${it.kind.name.lowercase()}] ${it.name}  ${it.address}${if (it.connected) "  connected" else ""}") }
            report.steps.forEach { s ->
                appendLine()
                appendLine("${s.title}: ${s.status.name.lowercase()}")
                s.logs.forEach { appendLine("  ${it.level.name.lowercase().padEnd(6)} ${it.text}") }
            }
        }
        CopyPasteManager.getInstance().setContents(StringSelection(text))
    }

    // ---------- helpers ----------

    private fun section(title: String, trailing: JComponent? = null): JComponent =
        JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.emptyTop(14)
            add(TitledSeparator(title), BorderLayout.CENTER)
            trailing?.let { add(it, BorderLayout.EAST) }
        }

    private fun displayName(d: DoctorEvent.Device) = d.model.ifBlank { serialOf(d.serial) }

    /** "adb-RZCX51G2MZA-7TDreP._adb-tls-connect._tcp" → "RZCX51G2MZA". */
    private fun serialOf(name: String): String =
        name.substringBefore("._adb").removePrefix("adb-").substringBeforeLast('-').ifBlank { name }

    private fun revalidateAll() {
        content.revalidate()
        content.repaint()
    }

    private fun scrollIntoView(c: JComponent) = ApplicationManager.getApplication().invokeLater {
        c.scrollRectToVisible(Rectangle(0, 0, c.width, c.height))
    }

    private fun onEdt(block: () -> Unit) =
        ApplicationManager.getApplication().invokeLater({ if (!project.isDisposed) block() }, ModalityState.any())

    override fun dispose() {
        pollTimer.stop()
        run?.cancel()
    }

    /** A vertical stack that tracks the viewport width, so wrapped text grows taller instead of wider. */
    private class ScrollableColumn : JPanel(VerticalLayout(0)), Scrollable {
        init { isOpaque = false }
        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
        override fun getScrollableUnitIncrement(r: Rectangle, o: Int, d: Int) = JBUI.scale(16)
        override fun getScrollableBlockIncrement(r: Rectangle, o: Int, d: Int) = r.height
        override fun getScrollableTracksViewportWidth() = true
        override fun getScrollableTracksViewportHeight() = false
    }

    companion object {
        const val PLUGIN_ID = "com.redfox.adbdoctor"
        private const val POLL_MS = 4_000
        const val LOCAL_NETWORK_URL = "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork"
        const val FIREWALL_URL = "x-apple.systempreferences:com.apple.preference.security?Firewall"
    }
}
