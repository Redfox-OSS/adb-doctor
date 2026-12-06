package com.redfox.adbdoctor

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.InputValidator
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent

private val HOST_PORT = Regex("""^\d{1,3}(\.\d{1,3}){3}:\d{1,5}$""")

object HostPortValidator : InputValidator {
    override fun checkInput(inputString: String?) = inputString?.trim()?.matches(HOST_PORT) == true
    override fun canClose(inputString: String?) = checkInput(inputString)
}

/** Asks for the pairing IP:port and the 6-digit code. The code is never stored. */
class PairDialog(project: Project, suggestedHostPort: String) : DialogWrapper(project) {

    private val hostField = JBTextField(suggestedHostPort, 22)
    private val codeField = JBPasswordField().apply { columns = 8 }

    val hostPort: String get() = hostField.text.trim()

    init {
        title = "Pair Device over Wi-Fi"
        setOKButtonText("Pair")
        init()
    }

    override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
        .addComponent(
            JBLabel(
                "<html>On the phone: <b>Developer options › Wireless debugging › Pair device with pairing code</b>.<br>" +
                    "Keep that dialog open and copy the IP:port and 6-digit code it shows.</html>",
            ),
        )
        .addLabeledComponent("Pairing IP:port:", hostField)
        .addLabeledComponent("Pairing code:", codeField)
        .addComponent(
            JBLabel(
                if (hostField.text.isNotEmpty()) "Pre-filled from the pairing service the phone is advertising."
                else "No pairing service seen yet; type the IP:port from the phone.",
            ).apply { componentStyle = com.intellij.util.ui.UIUtil.ComponentStyle.SMALL },
        )
        .panel

    override fun getPreferredFocusedComponent(): JComponent =
        if (hostField.text.isEmpty()) hostField else codeField

    override fun doValidate(): ValidationInfo? {
        if (!hostPort.matches(HOST_PORT)) return ValidationInfo("Enter the pairing address as IP:port", hostField)
        val code = codeField.password
        try {
            if (code.size != 6 || code.any { !it.isDigit() }) return ValidationInfo("The code is 6 digits", codeField)
        } finally {
            code.fill(' ')
        }
        return null
    }

    /** Hands the code over once and clears the field. The caller must wipe the returned array. */
    fun takeCode(): CharArray = codeField.password.also { codeField.text = "" }
}
