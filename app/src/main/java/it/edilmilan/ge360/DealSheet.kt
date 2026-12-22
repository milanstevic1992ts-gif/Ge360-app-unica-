package it.edilmilan.ge360

import android.app.Activity
import android.content.Intent
import android.widget.LinearLayout
import android.widget.Toast
import it.edilmilan.ge360.core.common.ClientReading
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.FollowUpStrategy
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.core.common.ui.tone
import it.edilmilan.ge360.preventivi.SimpleEstimateActivity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Tocco sul pallino: la temperatura della trattativa con il perche', la prossima
 * mossa e i segnali da segnare. Disegno: Figma, "Pannello · Temperatura".
 */
internal object DealSheet {
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

    fun show(activity: Activity, deal: DealBoard.Deal, onChanged: () -> Unit) {
        if (!deal.linked) { unlinked(activity, deal); return }
        activity.geLoad({
            val today = LocalDate.now(DealReader.zone)
            val snap = DealReader.read(activity, deal.estimateGe360Id, deal.clientGe360Id)
            // La riga e' riletta: dopo un segnale temperatura e mossa sono gia' cambiate.
            val fresh = DealReader.deals(activity, deal.clientGe360Id, today).firstOrNull { it.estimateGe360Id == deal.estimateGe360Id } ?: deal
            Triple(snap, fresh, today)
        }) { result ->
            result.onSuccess { (snap, fresh, today) -> render(activity, snap, fresh, today, onChanged) }
                .onFailure { toast(activity, it.message ?: "Trattativa non disponibile"); onChanged() }
        }
    }

    private fun render(activity: Activity, snap: DealReader.Snapshot, deal: DealBoard.Deal, today: LocalDate, onChanged: () -> Unit) {
        val plan = FollowUpStrategy.plan(snap.facts, today)
        val reading = plan.reading
        activity.geBottomSheet(reading.heat.label, deal.title() + " · " + FollowUpStrategy.euro(deal.total)) { box, sheet ->
            box.addView(activity.geStatusRow(
                reading.reasons.joinToString(" · ").ifBlank { "Non sai ancora che cosa pensa" },
                "Cosa lo frena: " + reading.doubt.label.replaceFirstChar { it.lowercase() }, "", reading.heat.tone()))
            box.addView(activity.geStatusRow("Prossima mossa: " + DealBoard.move(deal, today).replaceFirstChar { it.lowercase() },
                "Obiettivo: " + plan.goal.replaceFirstChar { it.lowercase() }, "", GeTone.INFO))
            box.addView(activity.geSectionLabel("Cosa ti ha detto o fatto?"))
            box.addView(activity.geFilterRow(ClientReading.Signal.values().map { it.label }, "") { label ->
                val signal = ClientReading.Signal.values().first { it.label == label }
                signal(activity, snap, signal) {
                    sheet.dismiss()
                    onChanged()
                    show(activity, deal, onChanged)
                }
            })
            fun button(view: android.view.View) = box.addView(view,
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.SM) })
            button(activity.gePrimaryButton("Messaggio e risposte pronte") { sheet.dismiss(); openStrategy(activity, deal) })
            button(activity.geSecondaryButton("Preventivo accettato") {
                sheet.dismiss()
                activity.startActivity(Intent(activity, EstimateAcceptedActivity::class.java)
                    .putExtra(EstimateAcceptedActivity.EXTRA_ESTIMATE_ID, deal.estimateGe360Id))
            })
            button(activity.geSecondaryButton("Apri il preventivo") { sheet.dismiss(); openEstimate(activity, deal.estimateGe360Id) })
        }.show()
    }

    private fun unlinked(activity: Activity, deal: DealBoard.Deal) {
        activity.geBottomSheet(ClientReading.Heat.UNKNOWN.label, deal.title()) { box, sheet ->
            box.addView(activity.geSignatureText(
                "Questo preventivo non è collegato a un cliente salvato: collegalo per segnare che cosa ti dice e vedere la temperatura.", GeType.BODY))
            box.addView(activity.gePrimaryButton("Apri il preventivo") { sheet.dismiss(); openEstimate(activity, deal.estimateGe360Id) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
        }.show()
    }

    /** Un segnale cambia la mossa e la data: si conferma con una nota facoltativa. */
    fun signal(activity: Activity, snap: DealReader.Snapshot, signal: ClientReading.Signal, onSaved: () -> Unit) {
        val today = LocalDate.now(DealReader.zone)
        val next = ClientReading.nextContact(signal, today)
        activity.geBottomSheet(signal.label, "Lo segno nella storia di ${snap.client.firstName.trim().ifBlank { "questo cliente" }}.") { box, sheet ->
            val note = activity.geInput("Che cosa ha detto? (facoltativo)", singleLine = false)
            box.addView(note)
            box.addView(activity.geSignatureText("Prossimo contatto: " + if (next == today) "oggi" else next.format(day), GeType.BODY, true).apply {
                setPadding(0, activity.dp(GeSpace.MD), 0, 0)
            })
            var saving = false
            box.addView(activity.geActionBar(
                activity.geSecondaryButton("Annulla") { sheet.dismiss() },
                activity.gePrimaryButton("Salva") {
                    // Un doppio tocco non deve segnare due volte la stessa cosa.
                    if (!saving) {
                        saving = true
                        val text = note.text.toString()
                        activity.geLoad({ DealReader.record(activity, snap, signal, text, next) }) { result ->
                            saving = false
                            result.onSuccess { sheet.dismiss(); toast(activity, "Segnato: mossa e messaggio aggiornati"); onSaved() }
                                .onFailure { toast(activity, "Non salvato: " + (it.message ?: "riprova")) }
                        }
                    }
                }
            ))
        }.show()
    }

    /** Senza cliente non c'e' strategia: si apre il preventivo per collegarlo. */
    fun openStrategy(activity: Activity, deal: DealBoard.Deal) {
        if (!deal.linked) { openEstimate(activity, deal.estimateGe360Id); return }
        activity.startActivity(Intent(activity, FollowUpStrategyActivity::class.java)
            .putExtra(FollowUpStrategyActivity.EXTRA_CLIENT_ID, deal.clientGe360Id)
            .putExtra(FollowUpStrategyActivity.EXTRA_ESTIMATE_ID, deal.estimateGe360Id))
    }

    fun openEstimate(activity: Activity, estimateId: String) =
        activity.startActivity(SimpleEstimateActivity.newIntent(activity, estimateId = estimateId))

    private fun toast(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
