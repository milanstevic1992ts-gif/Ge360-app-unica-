package it.edilmilan.ge360.core.common.ui

import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.JarvisOperationalCommand

    fun android.content.Context.showJarvisCommandEntry(onPreview: (JarvisOperationalCommand) -> Unit) {
        val input = EditText(this).apply {
            hint = "Scrivi il comando"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(android.text.InputFilter.LengthFilter(240))
        }
        val entry = MaterialAlertDialogBuilder(this).setTitle("Comando operativo locale")
            .setMessage("Piano di domani · Attività arretrate · Assegnazioni di oggi · Trasporto materiali · Preventivo a corpo da … euro · Proposta di rinvio")
            .setView(input).setNegativeButton("Annulla", null).setPositiveButton("Anteprima", null).create()
        entry.setOnShowListener {
            entry.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val command = JarvisOperationalCommand.parse(input.text.toString())
                if (command is JarvisOperationalCommand.Clarify) {
                    input.error = command.prompt
                    return@setOnClickListener
                }
                entry.dismiss()
                onPreview(command)
            }
        }
        entry.show()
    }
