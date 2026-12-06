package com.redfox.adbdoctor.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.util.IconLoader
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.JBColor
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBFont
import com.intellij.util.ui.JBUI
import com.redfox.adbdoctor.engine.StepStatus
import java.awt.Color
import java.awt.Font
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JTextArea

object DoctorIcons {
    val ToolWindow: Icon = IconLoader.getIcon("/icons/adbDoctor.svg", DoctorIcons::class.java)
    val Wifi: Icon = IconLoader.getIcon("/icons/deviceWifi.svg", DoctorIcons::class.java)
    val Usb: Icon = IconLoader.getIcon("/icons/deviceUsb.svg", DoctorIcons::class.java)

    fun of(status: StepStatus): Icon = when (status) {
        StepStatus.PENDING -> AllIcons.RunConfigurations.TestNotRan
        StepStatus.RUNNING -> AnimatedIcon.Default.INSTANCE
        StepStatus.OK, StepStatus.FIXED -> AllIcons.General.InspectionsOK
        StepStatus.INFO -> AllIcons.General.Information
        StepStatus.WARN -> AllIcons.General.Warning
        StepStatus.FAIL -> AllIcons.General.Error
        StepStatus.SKIPPED -> AllIcons.RunConfigurations.TestIgnored
    }
}

object DoctorColors {
    val secondary: Color get() = JBUI.CurrentTheme.ContextHelp.FOREGROUND
    val ok: Color = JBColor.namedColor("Label.successForeground", JBColor(0x208A3C, 0x5FB865))
    val error: Color = JBColor.namedColor("Label.errorForeground", JBColor(0xC7222D, 0xE55765))
    val warning: Color = JBColor.namedColor("Label.warningForeground", JBColor(0xA46704, 0xD6AE58))
}

/** A label that wraps to the width it is given (JLabel does not grow taller when it wraps). */
fun wrappingText(text: String, font: Font = JBFont.regular(), color: Color? = null): JTextArea =
    object : JTextArea(text) {
        override fun updateUI() {
            super.updateUI()
            this.font = font
        }
    }.apply {
        lineWrap = true
        wrapStyleWord = true
        isEditable = false
        isFocusable = false
        isOpaque = false
        border = JBUI.Borders.empty()
        this.font = font
        color?.let { foreground = it }
    }

fun boldLabel(text: String, font: Font = JBFont.regular().asBold()) = JBLabel(text).apply { this.font = font }

fun link(text: String, onClick: () -> Unit) = ActionLink(text) { onClick() }

fun JComponent.withVerticalPadding(top: Int, bottom: Int = top) = apply {
    border = JBUI.Borders.compound(border, JBUI.Borders.empty(top, 0, bottom, 0))
}

fun secondaryText(text: String) = wrappingText(text, JBFont.small(), DoctorColors.secondary)

fun gap(height: Int): JComponent = javax.swing.Box.createVerticalStrut(JBUI.scale(height)) as JComponent
