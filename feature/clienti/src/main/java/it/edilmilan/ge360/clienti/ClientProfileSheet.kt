package it.edilmilan.ge360.clienti

import android.app.Activity
import android.app.DatePickerDialog
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.FollowUpStrategy
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 2 — pannello "Come ragiona …": sei risposte a un tocco che
 * decidono come e quando ricontattare il cliente, piu' cosa vuole evitare e la
 * data che conta per lui. Usato dalla scheda cliente e
 * dalla schermata Strategia di sollecito.
 */
object ClientProfileSheet {
    fun show(activity: Activity, clientId: Long, onSaved: () -> Unit = {}) {
        activity.geLoad({ ClientStore(activity).use { it.get(clientId) } }) { result ->
            val client = result.getOrNull()
            if (client == null) { Toast.makeText(activity, "Cliente non trovato", Toast.LENGTH_LONG).show(); return@geLoad }
            showSheet(activity, client, onSaved)
        }
    }

    private fun showSheet(activity: Activity, client: ClientRecord, onSaved: () -> Unit) {
        var profile = ClientProfile.decode(client.profile)
        val name = client.firstName.trim().ifBlank { client.fullName() }
        val summary = activity.geSignatureText("", GeType.H3, true)
        val strategy = activity.geSignatureText("", GeType.BODY_SM)
        fun refresh() {
            summary.text = profile.summary().ifBlank { "Rispondi anche solo a una domanda" }
            strategy.text = hint(profile)
        }

        activity.geBottomSheet("Come ragiona $name", "Qualche tocco dopo il sopralluogo: serve a scegliere come e quando ricontattarlo.") { body, sheet ->
            fun <E> question(title: String, values: Array<E>, label: (E) -> String, current: E, onPick: (E) -> Unit) {
                body.addView(activity.ge360Eyebrow(title).apply { setPadding(0, activity.dp(GeSpace.MD), 0, 0) })
                val options = values.toList()
                body.addView(activity.geFilterRow(options.map(label), label(current)) { picked ->
                    options.firstOrNull { label(it) == picked }?.let { onPick(it); refresh() }
                })
            }
            question("Chi decide", ClientProfile.Decider.values(), { it.label }, profile.decider) { profile = profile.copy(decider = it) }
            question("Com'è fatto", ClientProfile.Style.values(), { it.label }, profile.style) { profile = profile.copy(style = it) }
            body.addView(activity.geSignatureText("Da cosa lo riconosci:\n" + ClientProfile.Style.values().filter { it.cue.isNotBlank() }
                .joinToString("\n") { it.label + ": " + it.cue }, GeType.CAPTION))
            question("Cosa conta di più", ClientProfile.Priority.values(), { it.label }, profile.priority) { profile = profile.copy(priority = it) }
            question("Come preferisce essere contattato", ClientProfile.Channel.values(), { it.label }, profile.channel) { profile = profile.copy(channel = it) }
            question("Quanto ci mette a decidere", ClientProfile.Pace.values(), { it.label }, profile.pace) { profile = profile.copy(pace = it) }
            question("Budget che ha detto", ClientProfile.Budget.values(), { it.label }, profile.budget) { profile = profile.copy(budget = it) }

            body.addView(activity.ge360Eyebrow("Cosa vuole evitare").apply { setPadding(0, activity.dp(GeSpace.MD), 0, 0) })
            val avoid = activity.geInput("Per esempio: polvere nel resto della casa", initial = profile.avoid)
            body.addView(avoid)
            body.addView(activity.ge360Eyebrow("Data importante per lui").apply { setPadding(0, activity.dp(GeSpace.MD), 0, 0) })
            val keyWhat = activity.geInput("Che cosa succede? Per esempio: trasloco", initial = profile.keyWhat)
            body.addView(keyWhat)
            val keyDay = activity.geSecondaryButton("") {}
            val clearDay = activity.geSecondaryButton("Togli la data") {}
            fun showDay() {
                keyDay.text = profile.keyOn?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)) ?: "Scegli il giorno"
                clearDay.visibility = if (profile.keyOn == null) View.GONE else View.VISIBLE
            }
            keyDay.setOnClickListener {
                val start = profile.keyOn ?: LocalDate.now()
                DatePickerDialog(activity, { _, year, month, day ->
                    profile = profile.copy(keyDate = LocalDate.of(year, month + 1, day).toString())
                    showDay()
                }, start.year, start.monthValue - 1, start.dayOfMonth).show()
            }
            clearDay.setOnClickListener { profile = profile.copy(keyDate = ""); showDay() }
            showDay()
            body.addView(keyDay, activity.geButtonParams())
            body.addView(clearDay, activity.geButtonParams())

            body.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = activity.brandRounded(Ge360Brand.PrimarySoft, Ge360Brand.PrimarySoft, GeRadius.CONTROL, 0)
                setPadding(activity.dp(GeSpace.MD), activity.dp(GeSpace.MD), activity.dp(GeSpace.MD), activity.dp(GeSpace.MD))
                addView(activity.ge360Eyebrow("Profilo"))
                addView(summary)
                addView(strategy)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.LG) })

            body.addView(activity.gePrimaryButton("Salva profilo") {
                val encoded = profile.copy(avoid = avoid.text.toString().trim().take(ClientProfile.TEXT_MAX),
                    keyWhat = keyWhat.text.toString().trim().take(ClientProfile.TEXT_MAX)).encode()
                activity.geLoad({ ClientStore(activity).use { it.updateProfile(client.id, encoded) } }) { saved ->
                    saved.onSuccess { sheet.dismiss(); Toast.makeText(activity, "Profilo salvato", Toast.LENGTH_SHORT).show(); onSaved() }
                        .onFailure { Toast.makeText(activity, "Non salvato: " + (it.message ?: "riprova"), Toast.LENGTH_LONG).show() }
                }
            }.apply { minimumHeight = activity.dp(GeTouch.COMFORTABLE) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
        }.show()
        refresh()
    }

    /** Una riga di strategia, la stessa logica del sollecito ma senza preventivo. */
    fun hint(profile: ClientProfile): String {
        if (profile.isEmpty) return "Senza profilo il sollecito usa un messaggio neutro."
        val parts = mutableListOf<String>()
        when (profile.priority) {
            ClientProfile.Priority.PRICE -> parts += "se esiste, mostra una variante più economica, altrimenti offri di rivedere le voci"
            ClientProfile.Priority.TIME -> parts += "dai una data di inizio concreta"
            ClientProfile.Priority.QUALITY -> parts += "manda foto di lavori simili e dei materiali"
            ClientProfile.Priority.TRUST -> parts += "proponi di vedere un lavoro finito"
            else -> {}
        }
        when (profile.decider) {
            ClientProfile.Decider.COUPLE, ClientProfile.Decider.FAMILY -> parts += "proponi di vederlo insieme"
            ClientProfile.Decider.ADMIN -> parts += "offri i documenti per l'assemblea"
            else -> {}
        }
        when (profile.style) {
            ClientProfile.Style.DIRECT -> parts += "scrivi breve, con una sola domanda"
            ClientProfile.Style.PRECISE -> parts += "offri di spiegare voce per voce"
            ClientProfile.Style.FRIENDLY -> parts += "meglio chiamare che scrivere"
            ClientProfile.Style.CAUTIOUS -> parts += "rassicura con i fatti e senza fretta"
            else -> {}
        }
        val first = FollowUpStrategy.sequenceDays(profile.pace).first()
        parts += "primo ricontatto dopo $first giorni"
        return "Strategia: " + parts.joinToString(", ") + "."
    }
}
