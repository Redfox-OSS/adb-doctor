package com.redfox.adbdoctor

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager

const val TOOL_WINDOW_ID = "ADB Wi-Fi Doctor"

class DoctorToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = DoctorPanel(project)
        val content = toolWindow.contentManager.factory.createContent(panel, "", false)
        Disposer.register(content, panel)
        toolWindow.contentManager.addContent(content)
    }
}

/** Opens the tool window, then hands its panel to [block]. */
private fun withPanel(project: Project, block: (DoctorPanel) -> Unit) {
    val window = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
    window.show {
        (window.contentManager.contents.firstOrNull()?.component as? DoctorPanel)?.let(block)
    }
}

abstract class DoctorAction : DumbAwareAction() {
    abstract fun perform(panel: DoctorPanel)
    override fun actionPerformed(e: AnActionEvent) {
        withPanel(e.project ?: return, ::perform)
    }
    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }
    override fun getActionUpdateThread() = ActionUpdateThread.BGT
}

class DiagnoseAction : DoctorAction() {
    override fun perform(panel: DoctorPanel) = panel.diagnose(fix = false)
}

class DiagnoseAndFixAction : DoctorAction() {
    override fun perform(panel: DoctorPanel) = panel.diagnose(fix = true)
}

class RestartServerAction : DoctorAction() {
    override fun perform(panel: DoctorPanel) = panel.restartServer()
}

class ConnectAction : DoctorAction() {
    override fun perform(panel: DoctorPanel) = panel.connect()
}

class PairAction : DoctorAction() {
    override fun perform(panel: DoctorPanel) = panel.pair()
}
