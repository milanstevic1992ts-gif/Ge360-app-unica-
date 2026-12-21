package it.edilmilan.ge360

import android.app.Activity
import android.text.InputType
import android.widget.LinearLayout
import android.widget.Toast
import it.edilmilan.ge360.SiteDayPlanner.Kind
import it.edilmilan.ge360.SiteDayPlanner.State
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geLinkButton
import it.edilmilan.ge360.core.common.ui.geSoftButton
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLabeledField
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow

/**
 * Passo 3 — pezzi condivisi da «Carico di domani» e «Fase di oggi»:
 * la riga di una cosa da caricare, il pannello per cambiarne lo stato,
 * il pannello per aggiungere una voce a mano.
 * Disegno: Figma, "Passo 3 · Giorno di cantiere" (P3·1b, P3·1c, P3·2c).
 */
internal object SiteDayUi {

    fun tone(state: State): GeTone = when (state) {
        State.LOADED -> GeTone.SUCCESS
        State.MISSING -> GeTone.DANGER
        State.TO_BUY -> GeTone.ACCENT
        State.ON_SITE -> GeTone.INFO
        State.TO_LOAD -> GeTone.NEUTRAL
    }

    /** Sotto il nome: quantita', nota del pacchetto, e se lo stesso attrezzo serve altrove. */
    fun detail(line: SiteDayPlanner.Line): String = listOf(
        line.quantityLabel,
        line.note,
        line.alsoAt.takeIf { it.isNotEmpty() }?.let { "Serve anche a " + it.joinToString(", ") }.orEmpty()
    ).filter { it.isNotBlank() }.joinToString(" · ")

    fun row(activity: Activity, line: SiteDayPlanner.Line, onClick: () -> Unit) =
        activity.geStatusRow(line.name, detail(line), line.state.label, tone(line.state), onClick)

    /**
     * Tocca una riga: Caricato / Manca / Da comprare / Gia' in cantiere / Da caricare,
     * oppure «Togli dalla lista». Scrive in background e poi richiama [changed].
     */
    fun lineSheet(activity: Activity, record: JobsiteRecord, line: SiteDayPlanner.Line, changed: () -> Unit) {
        val order = listOf(State.LOADED, State.MISSING, State.TO_BUY, State.ON_SITE, State.TO_LOAD)
        activity.geBottomSheet(line.name, listOf(line.siteTitle, line.phase).filter { it.isNotBlank() }.joinToString(" · ")) { body, sheet ->
            order.forEach { state ->
                val label = if (state == line.state) "✓ " + state.label else state.label
                body.addView((if (state == line.state) activity.gePrimaryButton(label) {} else activity.geSecondaryButton(label) {
                    write(activity, { SiteDayStore.setState(activity, record, line, state) }) { sheet.dismiss(); changed() }
                }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.SM) })
            }
            body.addView(activity.geSoftButton("Togli dalla lista") {
                write(activity, { SiteDayStore.hide(activity, line) }) { sheet.dismiss(); changed() }
            }, activity.geButtonParams(GeSpace.LG))
            body.addView(activity.geLinkButton("Annulla") { sheet.dismiss() }, activity.geButtonParams(GeSpace.SM))
        }.show()
    }

    /**
     * «+ Aggiungi voce»: attrezzo o materiale, nome, quantita'. Se i cantieri sono
     * piu' d'uno si sceglie quale. [state] e' lo stato di partenza (da caricare,
     * oppure da comprare quando la voce arriva da «Manca qualcosa?»).
     */
    fun addSheet(activity: Activity, records: List<JobsiteRecord>, phase: String, state: State, initial: String = "", changed: () -> Unit) {
        if (records.isEmpty()) return
        val title = if (state == State.TO_BUY) "Altra voce da comprare" else "Aggiungi voce"
        activity.geBottomSheet(title, if (records.size == 1) records.first().displayTitle() else null) { body, sheet ->
            var record = records.first()
            var kind = if (state == State.TO_BUY) Kind.MATERIAL else Kind.TOOL
            if (records.size > 1) body.addView(activity.geFilterRow(records.map { it.displayTitle() }, record.displayTitle()) { label ->
                record = records.firstOrNull { it.displayTitle() == label } ?: record
            })
            body.addView(activity.geFilterRow(listOf("Attrezzo", "Materiale"), if (kind == Kind.TOOL) "Attrezzo" else "Materiale") {
                kind = if (it == "Attrezzo") Kind.TOOL else Kind.MATERIAL
            })
            val name = activity.geInput("Es. Distanziatori 2 mm", initial = initial)
            body.geLabeledField("Cosa", name)
            val quantity = activity.geInput("1", inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, initial = "1")
            body.geLabeledField("Quantità", quantity)
            val unit = activity.geInput("pz", initial = "pz")
            body.geLabeledField("Unità (pz, sacchi, kg, m²…)", unit)
            body.addView(activity.gePrimaryButton(if (state == State.TO_BUY) "Segna da comprare" else "Aggiungi") {
                val what = name.text.toString().trim()
                if (what.isBlank()) { name.error = "Scrivi cosa serve"; return@gePrimaryButton }
                val q = quantity.text.toString().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
                if (q == null) { quantity.error = "Quantità non valida"; return@gePrimaryButton }
                val chosen = record
                val k = kind
                val u = unit.text.toString().trim().ifBlank { "pz" }
                write(activity, {
                    if (state == State.TO_BUY) SiteDayStore.markMissing(activity, chosen, phase.ifBlank { "cantiere" }, k, what, q, u)
                    else SiteDayStore.addItem(activity, chosen, k, what, q, u, state,
                        if (phase.isBlank()) "Aggiunto al carico" else "Fase: $phase")
                }) { sheet.dismiss(); changed() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
        }.show()
    }

    /** Scrittura in background con messaggio chiaro se qualcosa non va. */
    fun write(activity: Activity, work: () -> Unit, done: () -> Unit) {
        activity.geLoad(work) { result ->
            if (!activity.geIsAlive()) return@geLoad
            result.onSuccess { done() }.onFailure {
                Toast.makeText(activity, it.message ?: "Salvataggio non riuscito", Toast.LENGTH_LONG).show()
            }
        }
    }
}
