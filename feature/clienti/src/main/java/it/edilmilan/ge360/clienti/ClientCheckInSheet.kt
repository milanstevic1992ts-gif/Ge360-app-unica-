package it.edilmilan.ge360.clienti

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import it.edilmilan.ge360.core.common.ClientCheckIn
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientJourneyPolicy
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientReading
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geFieldLabel
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.geMultiChoiceRow
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * «Segna com'è andata»: pochi tocchi dopo un contatto, uguali per chi tratta e per
 * chi ha il cantiere aperto. La promessa diventa un'attivita' in agenda.
 * Disegno: Figma, "Motore cliente", schermate 3 e 5.
 */
object ClientCheckInSheet {
    private val zone: ZoneId = ZoneId.of("Europe/Rome")
    private const val OTHER_DATE = "Altra data…"
    private const val NOTHING = "Niente"

    private class Start(val client: ClientRecord, val working: Boolean, val known: Boolean,
                        /** Preventivi inviati e in attesa: quello che dice sposta la trattativa. */ val deals: List<DealBoard.Deal>)

    fun show(activity: Activity, clientGe360Id: String, onSaved: () -> Unit) {
        activity.geLoad({
            val (client, known) = ClientStore(activity).use { store ->
                val client = store.getByGe360Id(clientGe360Id) ?: error("Cliente non trovato")
                client to store.interactions(client.id, 100).any { ClientMind.Reaction.of(it.reason) != null }
            }
            Start(client, (ClientFlow.facts(activity, clientGe360Id)?.openJobsites ?: 0) > 0, known,
                ClientFlow.deals(activity, clientGe360Id).orEmpty().filter { it.linked })
        }) { result ->
            result.onSuccess { render(activity, it, onSaved) }
                .onFailure { toast(activity, it.message ?: "Cliente non disponibile") }
        }
    }

    private fun render(activity: Activity, start: Start, onSaved: () -> Unit) {
        val client = start.client
        val contacts = ClientCheckIn.contacts(start.working)
        var contact = contacts.first()
        var impression: ClientMind.Reaction? = null
        var facts = emptySet<ClientMind.Reaction>()
        var promise = ClientCheckIn.Promise.NONE
        val options = ClientCheckIn.dueOptions(LocalDateTime.now(zone))
        var due = options.first().at
        var deal = start.deals.firstOrNull()
        var signal: ClientReading.Signal? = null
        var saving = false

        activity.geBottomSheet("Segna com'è andata", client.fullName()) { body, sheet ->
            body.addView(activity.geFieldLabel("Che cosa è stato?"))
            body.addView(activity.geFilterRow(contacts.map { it.label }, contact.label) { label ->
                contact = contacts.first { it.label == label }
            })
            body.addView(activity.geFieldLabel(if (start.known) "Com'era, rispetto al solito?" else "Com'era?"))
            body.addView(activity.geFilterRow(ClientMind.Reaction.IMPRESSIONS.map { it.label }, "") { label ->
                impression = ClientMind.Reaction.of(label)
            })
            if (start.deals.isNotEmpty()) {
                body.addView(activity.geFieldLabel(if (start.deals.size == 1) "Che cosa dice del preventivo?" else "Di quale preventivo ha parlato?"))
                if (start.deals.size > 1) {
                    val names = start.deals.associateBy { it.work.ifBlank { "Preventivo" } + " · " + it.number }
                    body.addView(activity.geFilterRow(names.keys.toList(), names.keys.first()) { deal = names[it] })
                }
                body.addView(activity.geFilterRow(listOf(NOTHING) + ClientReading.Signal.values().map { it.label }, NOTHING) { label ->
                    signal = ClientReading.Signal.values().firstOrNull { it.label == label }
                })
            }
            // Finche' tratta parlano i segnali del preventivo: chiedere le stesse cose due volte non serve.
            val choices = if (start.working || start.deals.isEmpty()) ClientCheckIn.reactions(start.working) else emptyList()
            if (choices.isNotEmpty()) {
                body.addView(activity.geFieldLabel("Che cosa ha fatto o detto? Anche più di una"))
                body.addView(activity.geMultiChoiceRow(choices.map { it.label }) { chosen ->
                    facts = choices.filter { it.label in chosen }.toSet()
                })
            }

            body.addView(activity.geFieldLabel("Gli hai promesso qualcosa?"))
            val other = activity.geInput("Che cosa gli hai promesso?")
            val dueText = activity.geSignatureText("", GeType.BODY, true)
            fun refresh() {
                dueText.text = "Promemoria: " + ClientJourneyPolicy.whenLabel(due.atZone(zone).toInstant().toEpochMilli(), zone)
            }
            val dueBox = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                addView(other)
                addView(activity.geFieldLabel("Entro quando?"))
                addView(activity.geFilterRow(options.map { it.label } + OTHER_DATE, options.first().label) { label ->
                    val option = options.firstOrNull { it.label == label }
                    if (option != null) { due = option.at; refresh() }
                    else DatePickerDialog(activity, { _, year, month, day ->
                        TimePickerDialog(activity, { _, hour, minute ->
                            due = LocalDateTime.of(year, month + 1, day, hour, minute)
                            refresh()
                        }, due.hour, due.minute, true).show()
                    }, due.year, due.monthValue - 1, due.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() }.show()
                })
                addView(dueText)
            }
            body.addView(activity.geFilterRow(ClientCheckIn.Promise.values().map { it.label }, promise.label) { label ->
                promise = ClientCheckIn.Promise.values().first { it.label == label }
                dueBox.visibility = if (promise == ClientCheckIn.Promise.NONE) View.GONE else View.VISIBLE
                other.visibility = if (promise == ClientCheckIn.Promise.OTHER) View.VISIBLE else View.GONE
            })
            body.addView(dueBox)
            refresh()

            body.addView(activity.geFieldLabel("Nota facoltativa"))
            val note = activity.geInput("Scrivi il fatto, solo se serve", singleLine = false)
            body.addView(note)

            body.addView(activity.gePrimaryButton("Salva") {
                val text = ClientCheckIn.promiseText(promise, other.text.toString())
                val at = due.atZone(zone).toInstant().toEpochMilli()
                when {
                    saving -> Unit
                    promise != ClientCheckIn.Promise.NONE && text.isBlank() -> { other.error = "Scrivi che cosa hai promesso" }
                    promise != ClientCheckIn.Promise.NONE && at <= System.currentTimeMillis() -> toast(activity, "Scegli un orario futuro")
                    else -> {
                        saving = true
                        val written = note.text.toString()
                        val reactions = ClientCheckIn.ordered(impression, facts)
                        val picked = contact
                        val said = signal
                        val about = deal
                        activity.geLoad({ save(activity, client, picked, reactions, written, text, at, about, said) }) { result ->
                            saving = false
                            result.onSuccess { missing ->
                                sheet.dismiss()
                                ClientBackupManager.performSoon(activity)
                                toast(activity, if (missing.isEmpty()) "Segnato" else "Segnato, ma non salvato: " + missing.joinToString(" e ") + ". Aggiungilo a mano")
                                onSaved()
                            }.onFailure { toast(activity, "Non salvato: " + (it.message ?: "riprova")) }
                        }
                    }
                }
            }.apply { minimumHeight = activity.dp(GeTouch.COMFORTABLE) }, activity.geButtonParams())
            body.addView(activity.geSignatureText("Resta solo tuo: non entra nei preventivi né nei messaggi.", GeType.CAPTION))
        }.show()
    }

    /** Le parti non riuscite dopo il contatto: sono archivi diversi, non si finge che sia tutto a posto. */
    private fun save(activity: Activity, client: ClientRecord, contact: ClientCheckIn.Contact, reactions: List<ClientMind.Reaction>,
                     note: String, promise: String, dueAt: Long,
                     deal: DealBoard.Deal?, signal: ClientReading.Signal?): List<String> {
        val whenText = if (promise.isBlank()) "" else ClientJourneyPolicy.whenLabel(dueAt, zone)
        ClientStore(activity).use {
            it.checkIn(client.ge360Id, contact, reactions, note, if (promise.isBlank()) "" else "$promise · entro $whenText")
        }
        val missing = mutableListOf<String>()
        if (deal != null && signal != null && runCatching { ClientFlow.saveSignal(activity, deal, signal) }.isFailure)
            missing += "quello che dice del preventivo"
        if (promise.isNotBlank() && runCatching {
            ClientFlow.saveFollowUp(activity, ClientFlow.FollowUp(client.ge360Id,
                ClientCheckIn.taskTitle(client.firstName.trim().ifBlank { client.fullName() }, promise),
                "Promesso il giorno del contatto: " + contact.label.lowercase(), dueAt))
        }.isFailure) missing += "il promemoria in agenda"
        return missing
    }

    private fun toast(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
