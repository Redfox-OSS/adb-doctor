package com.redfox.adbdoctor.ui

import com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI
import com.intellij.ui.IdeBorderFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.components.JBTextField
import com.intellij.ui.components.panels.VerticalLayout
import com.intellij.util.ui.JBFont
import com.intellij.util.ui.JBUI
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JPanel

val HOST_PORT = Regex("""^\d{1,3}(\.\d{1,3}){3}:\d{1,5}$""")

/**
 * Inline pairing form. The code field is masked, handed over once as a CharArray and cleared;
 * it is never stored or logged.
 */
class PairCard(
    private val onPair: (hostPort: String, code: CharArray) -> Unit,
    private val onCancel: () -> Unit,
) : JPanel(VerticalLayout(JBUI.scale(6))) {

    private val hostField = JBTextField(18).apply { emptyText.text = "192.168.0.9:37123" }
    private val codeField = JBPasswordField().apply { columns = 7 }
    private val error = JBLabel().apply { foreground = DoctorColors.error; isVisible = false }
    private val pairButton = JButton("Pair").apply { putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, true) }
    private val hint = secondaryText("")

    init {
        border = JBUI.Borders.compound(IdeBorderFactory.createRoundedBorder(), JBUI.Borders.empty(10))
        add(boldLabel("Pair this ${com.redfox.adbdoctor.engine.DoctorEngine.host.computer} with the phone", JBFont.regular().asBold()))
        add(
            wrappingText(
                "On the phone open Settings › Developer options › Wireless debugging › " +
                    "Pair device with pairing code. Keep that screen open and enter what it shows.",
            ),
        )
        add(row(JBLabel("IP address & port"), hostField))
        add(row(JBLabel("6-digit code"), codeField))
        add(hint)
        add(error)
        add(
            JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                add(pairButton)
                add(JButton("Cancel").apply { addActionListener { onCancel() } })
            },
        )
        pairButton.addActionListener { submit() }
        codeField.addActionListener { submit() }
        hostField.addActionListener { codeField.requestFocusInWindow() }
    }

    /** Shows the card, pre-filled with the pairing address the phone is advertising, if any. */
    fun open(suggested: String) {
        if (suggested.isNotBlank() && HOST_PORT.matches(suggested)) hostField.text = suggested
        hint.text = if (HOST_PORT.matches(hostField.text)) "Filled in from the pairing screen the phone is showing."
        else "Type the IP address & port shown under the code on the phone."
        codeField.text = ""
        showError(null)
        setBusy(false)
        (if (hostField.text.isBlank()) hostField else codeField).requestFocusInWindow()
    }

    /** Updates the address when the phone starts advertising a pairing service while the card is open. */
    fun offerAddress(address: String) {
        if (hostField.text.isBlank() && HOST_PORT.matches(address)) {
            hostField.text = address
            hint.text = "Filled in from the pairing screen the phone is showing."
        }
    }

    fun showError(message: String?) {
        error.text = message.orEmpty()
        error.isVisible = message != null
    }

    fun setBusy(busy: Boolean) {
        pairButton.isEnabled = !busy
        pairButton.text = if (busy) "Pairing…" else "Pair"
        hostField.isEnabled = !busy
        codeField.isEnabled = !busy
    }

    private fun submit() {
        val host = hostField.text.trim()
        if (!HOST_PORT.matches(host)) return showError("Enter the address as IP:port, e.g. 192.168.0.9:37123")
        val code = codeField.password
        if (code.size != 6 || code.any { !it.isDigit() }) {
            code.fill(' ')
            return showError("The code is the 6 digits shown on the phone")
        }
        codeField.text = ""
        showError(null)
        setBusy(true)
        onPair(host, code)
    }

    private fun row(label: JBLabel, field: javax.swing.JComponent) =
        JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0)).apply {
            isOpaque = false
            label.preferredSize = JBUI.size(110, label.preferredSize.height)
            add(label)
            add(field)
        }
}
