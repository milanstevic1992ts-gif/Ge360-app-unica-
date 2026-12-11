package it.edilmilan.ge360

import android.app.DatePickerDialog
import android.content.Context
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.centrocantiere.OperationsCategory
import it.edilmilan.ge360.centrocantiere.QuickCapturePolicy
import it.edilmilan.ge360.centrocantiere.QuickCaptureRequest
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import java.time.LocalDate
import java.util.UUID

/** Compact offline form. The host owns asynchronous saving and validates the real site. */
internal class QuickCaptureDialog(
    private val context: Context,
    private val read: OperationsBoardRead,
    private val preferredScope: String?,
    private val defaultCategory: OperationsCategory = OperationsCategory.GENERAL,
    private val allowedCategories: Set<OperationsCategory> = OperationsCategory.values().toSet(),
    private val initialTitle: String = "",
    private val submit: (QuickCaptureRequest, (Result<Unit>) -> Unit) -> Unit
) {
    fun show(): AlertDialog {
        val scopes = listOf("" to "Scegli cantiere",
            QuickCapturePolicy.GENERAL_SCOPE to "Attività aziendale generale") +
            read.jobs.filter { it.ge360Id.isNotBlank() && it.ge360Id != QuickCapturePolicy.GENERAL_SCOPE }
                .distinctBy { it.ge360Id }.map { it.ge360Id to it.displayTitle() }
        val categories = (listOf(defaultCategory) + OperationsCategory.values().filter { it != defaultCategory })
            .filter { it in allowedCategories }
        require(categories.isNotEmpty())
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), context.dp(12))
        }
        fun label(value: String) = TextView(context).apply { text = value; textSize = 13f }
        fun spinner(values: List<String>) = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, values)
            minimumHeight = context.dp(48)
        }
        val title = EditText(context).apply {
            hint = "Es. portare il laser"
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(180))
            setText(initialTitle)
        }
        val site = spinner(scopes.map { it.second })
        site.setSelection(scopes.indexOfFirst { it.first == preferredScope }.coerceAtLeast(0))
        val suggestions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label("Cosa devi fare?"))
        body.addView(title)
        body.addView(label("Cantiere"))
        body.addView(site)
        body.addView(suggestions)
        fun renderSuggestions() {
            suggestions.removeAllViews()
            val scope = scopes.getOrNull(site.selectedItemPosition)?.first.orEmpty()
            val values = read.suggestions[scope].orEmpty()
            if (values.isNotEmpty()) {
                suggestions.addView(context.geSecondaryButton("Riusa una lavorazione precedente") {
                    MaterialAlertDialogBuilder(context).setTitle("Attività precedenti")
                        .setItems(values.toTypedArray()) { _, index ->
                            title.setText(values[index]); title.setSelection(title.text.length)
                        }.show()
                })
            }
        }
        site.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = renderSuggestions()
            override fun onNothingSelected(parent: AdapterView<*>?) = renderSuggestions()
        }
        renderSuggestions()
        body.addView(label("Quando?"))
        val timing = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
        fun radio(value: String) = RadioButton(context).apply {
            id = View.generateViewId()
            text = value
            minHeight = context.dp(48)
            timing.addView(this)
        }
        val today = radio("Oggi")
        val tomorrow = radio("Domani")
        val custom = radio("Scegli data")
        val undated = radio("Senza data")
        timing.check(today.id)
        var selectedDate: LocalDate? = null
        custom.setOnClickListener {
            val initial = selectedDate ?: LocalDate.now()
            DatePickerDialog(context, { _, y, m, d ->
                selectedDate = LocalDate.of(y, m + 1, d)
                custom.text = "Data · " + selectedDate.toString()
                timing.check(custom.id)
            }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
        }
        body.addView(timing)
        val details = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val category = spinner(categories.map { it.label })
        val description = EditText(context).apply {
            hint = "Nota facoltativa"
            minLines = 2
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        details.addView(label("Categoria"))
        details.addView(category)
        details.addView(description)
        body.addView(context.geSecondaryButton("Altri dettagli") {
            details.visibility = if (details.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        body.addView(details)
        val error = label("").apply { visibility = View.GONE }
        body.addView(error)
        val dialog = MaterialAlertDialogBuilder(context).setTitle("Nuova attività")
            .setView(ScrollView(context).apply { addView(body) })
            .setPositiveButton("Salva", null).setNeutralButton("Salva e altra", null)
            .setNegativeButton("Annulla", null).create()
        var requestId = UUID.randomUUID().toString()
        var pending: QuickCaptureRequest? = null
        var busy = false
        fun enableTree(v: View, enabled: Boolean) {
            v.isEnabled = enabled
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) enableTree(v.getChildAt(i), enabled)
        }
        dialog.setOnShowListener {
            fun save(another: Boolean) {
                if (busy) return
                val scope = scopes.getOrNull(site.selectedItemPosition)?.first.orEmpty()
                if (scope.isBlank()) {
                    error.text = "Scegli un cantiere o attività aziendale generale"
                    error.visibility = View.VISIBLE
                    return
                }
                if (title.text.toString().isBlank()) { title.error = "Scrivi cosa devi fare"; return }
                val date = when (timing.checkedRadioButtonId) {
                    today.id -> LocalDate.now()
                    tomorrow.id -> LocalDate.now().plusDays(1)
                    custom.id -> selectedDate ?: run {
                        error.text = "Scegli la data"; error.visibility = View.VISIBLE; return
                    }
                    else -> null
                }
                // Retry a failed/uncertain request with the exact same payload and UUID.
                val request = pending ?: QuickCaptureRequest(requestId, scope, title.text.toString(),
                    date, categories[category.selectedItemPosition.coerceIn(0, categories.lastIndex)],
                    description.text.toString())
                pending = request
                busy = true
                dialog.setCancelable(false)
                enableTree(body, false)
                listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE)
                    .forEach { dialog.getButton(it).isEnabled = false }
                error.text = "Salvataggio…"; error.visibility = View.VISIBLE
                submit(request) { result ->
                    busy = false
                    if (dialog.isShowing) {
                        dialog.setCancelable(true)
                        listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE)
                            .forEach { dialog.getButton(it).isEnabled = true }
                        result.onSuccess {
                            pending = null
                            if (!another) dialog.dismiss()
                            else {
                                requestId = UUID.randomUUID().toString()
                                enableTree(body, true)
                                title.setText("")
                                description.setText("")
                                error.visibility = View.GONE
                                title.requestFocus()
                            }
                        }.onFailure {
                            // Keep the exact payload frozen until retry or explicit cancel.
                            error.text = "Salvataggio non confermato. Riprova con gli stessi dati o annulla e verifica la lavagna."
                            error.visibility = View.VISIBLE
                        }
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(false) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(true) }
            title.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        return dialog
    }
}
