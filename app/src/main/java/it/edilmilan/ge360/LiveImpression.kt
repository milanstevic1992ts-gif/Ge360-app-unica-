package it.edilmilan.ge360

import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.RelationshipRules
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ui.*

/** Le stesse reazioni della scheda cliente: qui si segnano dal cantiere. */
private val impressions = ClientMind.Reaction.values().associate { it.label to it.relation }

internal fun LiveJobsite.impressionChoices(data: LiveDataSet) =
    screen.geFilterRow(impressions.keys.toList(), "") { impression(data, it) }

private fun LiveJobsite.impression(data: LiveDataSet, initial: String) = with(screen) {
    val person = data.client ?: return@with
    geBottomSheet("Com’è ${person.firstName.ifBlank { "il cliente" }} oggi?",
        "L’impressione resta nello storico del cliente.") { body, sheet ->
        var reason = initial
        val preview = geSignatureText("", GeType.H3, true)
        fun update() {
            val result = RelationshipRules.preview(person.pulse, person.temperature, impressions.getValue(reason))
            preview.text = "Polso ${person.pulse} → ${result.pulse}"
        }
        body.addView(geFilterRow(impressions.keys.toList(), reason) { reason = it; update() })
        val note = geInput("Cosa ha detto?", singleLine = false)
        body.geLabeledField("Nota facoltativa", note)
        body.addView(preview)
        update()
        val suggest = CheckBox(screen).apply {
            text = "Lo segno come nuova richiesta nelle note del cliente?"
            minHeight = dp(GeTouch.MINIMUM)
            visibility = View.GONE
        }
        note.doAfterTextChanged {
            val show = LiveRules.requestHint(it.toString())
            if (!show) suggest.isChecked = false
            suggest.visibility = if (show) View.VISIBLE else View.GONE
        }
        body.addView(suggest)
        body.addView(gePrimaryButton("Salva impressione") {
            val code = data.site.code.ifBlank { data.site.ge360Id }
            val detail = listOf("Cantiere: $code", note.text.toString().trim()).filter { it.isNotBlank() }.joinToString("\n")
            val request = if (suggest.isChecked) "Nuova richiesta · $detail" else null
            val choice = reason
            write({
                ClientStore(context).use { it.addInteraction(person.id, impressions.getValue(choice),
                    choice, detail, request, person) }
            }) { sheet.dismiss() }
        })
    }.show()
}
