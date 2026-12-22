package it.edilmilan.ge360.clienti

import android.app.Activity
import android.widget.Toast
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText

/** Segna una reazione del cliente: muove il polso, la temperatura e il profilo della mentalita'. */
object ClientReactionSheet {
    fun show(activity: Activity, clientGe360Id: String, reaction: ClientMind.Reaction, onSaved: () -> Unit) {
        activity.geBottomSheet(reaction.label, "Resta nella storia del cliente, con la data di oggi.") { box, sheet ->
            val note = activity.geInput("Che cosa è successo? (facoltativo)", singleLine = false)
            box.addView(note)
            box.addView(activity.geSignatureText("Scrivi il fatto, non un giudizio: tra un anno ti serve sapere che cosa è successo.", GeType.CAPTION))
            var saving = false
            box.addView(activity.geActionBar(
                activity.geSecondaryButton("Annulla") { sheet.dismiss() },
                activity.gePrimaryButton("Salva") {
                    if (!saving) {
                        saving = true
                        val text = note.text.toString().trim()
                        activity.geLoad({
                            ClientStore(activity).use { store ->
                                val client = store.getByGe360Id(clientGe360Id) ?: error("Cliente non trovato")
                                store.addInteraction(client.id, reaction.relation, reaction.label, text)
                            }
                        }) { result ->
                            saving = false
                            result.onSuccess { sheet.dismiss(); onSaved() }
                                .onFailure { Toast.makeText(activity, "Non salvato: " + (it.message ?: "riprova"), Toast.LENGTH_LONG).show() }
                        }
                    }
                }
            ))
        }.show()
    }
}
