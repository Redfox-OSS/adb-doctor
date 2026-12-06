package com.redfox.adbdoctor

import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.ui.ConsoleView
import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.ThrowableComputable
import javax.swing.Icon

/** Tool window body: a toolbar of fixes over a console that shows the script's output. */
class DoctorPanel(private val project: Project) : SimpleToolWindowPanel(false, true), Disposable {

    private val console: ConsoleView =
        TextConsoleBuilderFactory.getInstance().createBuilder(project).console.also { Disposer.register(this, it) }

    @Volatile
    private var running = false

    init {
        val group = DefaultActionGroup().apply {
            add(action("Diagnose", "Run every check; changes nothing", AllIcons.Actions.Execute) { diagnose(fix = false) })
            add(action("Diagnose and Fix", "Run every check and apply safe fixes (restart adb, connect)", AllIcons.Actions.QuickfixBulb) { diagnose(fix = true) })
            addSeparator()
            add(action("Restart adb Server", "adb kill-server && adb start-server", AllIcons.Actions.Restart) { restartServer() })
            add(action("Connect…", "adb connect to the advertised device or an IP:port", AllIcons.Nodes.Plugin) { connect() })
            add(action("Pair with Code…", "adb pair using the code shown on the phone", AllIcons.General.User) { pair() })
            add(action("USB to Wi-Fi", "adb tcpip 5555 on a USB-connected phone, then connect", AllIcons.General.ArrowRight) { run("usb-to-wifi") })
            addSeparator()
            add(action("Open Local Network Settings", "macOS Privacy & Security > Local Network", AllIcons.General.Settings) {
                BrowserUtil.browse("x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork")
            })
            add(action("Clear", "Clear the output", AllIcons.Actions.GC, needsIdle = false) { console.clear() })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AdbWifiDoctor", group, false)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)
        setContent(console.component)
        console.print(
            "ADB Wi-Fi Doctor: press Diagnose (read-only) or Diagnose and Fix.\n",
            ConsoleViewContentType.SYSTEM_OUTPUT,
        )
    }

    fun diagnose(fix: Boolean) = if (fix) run("diagnose", "--fix") else run("diagnose")

    fun restartServer() {
        val ok = Messages.showOkCancelDialog(
            project,
            "Restarting the adb server drops every adb connection on this Mac for a moment, " +
                "including running debug sessions and installs.",
            "Restart adb Server",
            "Restart",
            Messages.getCancelButton(),
            Messages.getWarningIcon(),
        )
        if (ok == Messages.OK) run("restart")
    }

    fun connect() {
        val services = fetchServices() ?: return
        val advertised = services.firstOrNull { it.kind == "connect" }?.address.orEmpty()
        val target = Messages.showInputDialog(
            project,
            "Device IP:port (the address on the phone's Wireless debugging screen, not the pairing port):",
            "Connect over Wi-Fi",
            null,
            advertised,
            HostPortValidator,
        ) ?: return
        run("connect", target.trim())
    }

    fun pair() {
        val services = fetchServices() ?: return
        val dialog = PairDialog(project, services.firstOrNull { it.kind == "pairing" }?.address.orEmpty())
        if (!dialog.showAndGet()) return
        val code = dialog.takeCode()
        try {
            run("pair", dialog.hostPort, stdin = code)
        } finally {
            code.fill(' ')
        }
    }

    /** Returns the mDNS services, or null if the user cancelled. An empty list means nothing advertised. */
    private fun fetchServices(): List<DoctorScript.Service>? = try {
        ProgressManager.getInstance().runProcessWithProgressSynchronously(
            ThrowableComputable<List<DoctorScript.Service>, Exception> { DoctorScript.services() },
            "Looking for devices on Wi-Fi…",
            true,
            project,
        )
    } catch (e: ProcessCanceledException) {
        null
    } catch (e: Exception) {
        emptyList()
    }

    private fun run(vararg args: String, stdin: CharArray? = null) {
        if (running) return
        running = true
        console.clear()
        val handler = try {
            DoctorScript.start(*args, stdin = stdin)
        } catch (e: Exception) {
            running = false
            console.print("Could not start adb-doctor: ${e.message}\n", ConsoleViewContentType.ERROR_OUTPUT)
            return
        }
        handler.addProcessListener(object : ProcessListener {
            override fun processTerminated(event: ProcessEvent) {
                running = false
                ApplicationManager.getApplication().invokeLater({
                    ActivityTracker.refresh()
                }, ModalityState.any())
            }
        })
        console.attachToProcess(handler)
        handler.startNotify()
    }

    private fun action(
        text: String,
        description: String,
        icon: Icon,
        needsIdle: Boolean = true,
        block: () -> Unit,
    ) = object : DumbAwareAction(text, description, icon) {
        override fun actionPerformed(e: AnActionEvent) = block()
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = !needsIdle || !running
        }
        override fun getActionUpdateThread() = ActionUpdateThread.BGT
    }

    override fun dispose() = Unit

    private object ActivityTracker {
        fun refresh() = com.intellij.ide.ActivityTracker.getInstance().inc()
    }
}
