package com.redfox.adbdoctor.ui

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.panels.VerticalLayout
import com.intellij.util.ui.JBFont
import com.intellij.util.ui.JBUI
import com.redfox.adbdoctor.engine.ProblemReport
import java.awt.BorderLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import javax.swing.AbstractAction
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/**
 * Shows exactly what will be sent, lets the user describe the problem, then opens their mail app.
 * [buildReport] turns the description into the anonymised report.
 */
class ReportDialog(project: Project, private val buildReport: (String) -> String) : DialogWrapper(project) {

    private val description = JBTextArea(4, 60).apply {
        lineWrap = true
        wrapStyleWord = true
        emptyText.text = "What were you trying to do, and what went wrong?"
    }
    private val preview = JBTextArea(buildReport(""), 14, 60).apply {
        isEditable = false
        font = JBFont.small()
    }

    init {
        title = "Report a Problem"
        setOKButtonText("Open in Mail")
        description.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = refresh()
            override fun removeUpdate(e: DocumentEvent) = refresh()
            override fun changedUpdate(e: DocumentEvent) = refresh()
        })
        init()
    }

    private fun refresh() {
        preview.text = buildReport(description.text)
        preview.caretPosition = 0
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
        add(
            JPanel(VerticalLayout(JBUI.scale(8))).apply {
                add(
                    wrappingText(
                        "This opens your mail app with a report to ${ProblemReport.EMAIL}. It holds no user name, " +
                            "Wi-Fi name or device serial numbers: below is exactly what will be sent, and you can edit it in your mail app before sending.",
                    ),
                )
                add(boldLabel("What happened"))
                add(JBScrollPane(description))
                add(boldLabel("Report"))
            },
            BorderLayout.NORTH,
        )
        add(JBScrollPane(preview), BorderLayout.CENTER) // fills the rest of the dialog
        preferredSize = JBUI.size(560, 520)
    }

    override fun getPreferredFocusedComponent(): JComponent = description

    override fun createLeftSideActions(): Array<Action> = arrayOf(
        object : AbstractAction("Copy Report") {
            override fun actionPerformed(e: ActionEvent) {
                CopyPasteManager.getInstance().setContents(StringSelection(preview.text))
            }
        },
    )

    override fun doOKAction() {
        val text = preview.text
        CopyPasteManager.getInstance().setContents(StringSelection(text)) // in case the mail app trims a long body
        BrowserUtil.browse(ProblemReport.mailto(text))
        super.doOKAction()
    }
}
