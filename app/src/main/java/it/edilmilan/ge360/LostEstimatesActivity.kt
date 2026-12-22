package it.edilmilan.ge360

import android.content.Context
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.agenda.AgendaReminderScheduler
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.clienti.ClientFactualEventV1
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.LostEstimateRow
import it.edilmilan.ge360.preventivi.LostEstimates
import it.edilmilan.ge360.preventivi.SimpleEstimateActivity
import it.edilmilan.ge360.preventivi.SimpleEstimatePricing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Chiude i preventivi scaduti e ferma i loro solleciti. Mai sul thread principale. */
internal object LostEstimatesFlow {
    @Synchronized fun closeExpired(context: Context): Int {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        // Chi ha chiesto di essere risentito piu' avanti non e' perso: si aspetta quel giorno.
        val planned = AgendaStore(app).list().filter { !it.completed && it.dueAt > now && it.title.startsWith(ClientFlowWiring.FOLLOW_UP_PREFIX) }
        val closed = EstimateStore(app).use { store ->
            store.expireSent(now) { r -> r.clientGe360Id.isNotBlank() && planned.any {
                it.clientGe360Id == r.clientGe360Id && it.body.substringBefore(" · ").trim() == "Preventivo ${r.number}" } }
        }
        closed.forEach { r ->
            runCatching { stopFollowUps(app, r.clientGe360Id, r.number) }
            if (r.clientGe360Id.isNotBlank()) runCatching {
                note(app, r.clientGe360Id, "Preventivo ${r.number} scaduto senza risposta")
            }
        }
        return closed.size
    }

    /** Solo i ricontatti di questo preventivo: un altro ancora in attesa tiene i suoi. */
    fun stopFollowUps(context: Context, clientId: String, number: String) {
        if (clientId.isBlank() || number.isBlank()) return
        val agenda = AgendaStore(context)
        agenda.list().filter { it.clientGe360Id == clientId && !it.completed && it.title.startsWith(ClientFlowWiring.FOLLOW_UP_PREFIX) &&
            it.body.substringBefore(" · ").trim() == "Preventivo $number" }.forEach { agenda.setCompleted(it.id, true) }
        AgendaReminderScheduler.reschedule(context)
    }

    fun note(context: Context, clientId: String, text: String) = ClientStore(context).use {
        it.addFactualEvent(ClientFactualEventV1(UUID.randomUUID().toString(), clientId, null, "Follow-up", text, "Manuale",
            operatorLabel = "GE360", occurredAt = System.currentTimeMillis()))
    }
}

/**
 * «Non acquisiti»: chi ha rifiutato o non ha risposto, e perche'.
 * Disegno: Figma, "Preventivi · Non acquisiti".
 */
class LostEstimatesActivity : BaseGeActivity() {
    private val zone = ZoneId.of("Europe/Rome")
    private val day = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        geLoad({
            LostEstimatesFlow.closeExpired(this)
            EstimateStore(applicationContext).use { it.lostEstimates() }
        }) { result ->
            body.removeAllViews()
            body.addView(gePageTitle("PREVENTIVI", "Non acquisiti") { finish() })
            result.onSuccess(::render).onFailure {
                body.addView(geEmptyState("Elenco non disponibile", it.message ?: "Archivio non leggibile", "Riprova") { load() })
            }
        }
    }

    private fun closedOn(row: LostEstimateRow): LocalDate = Instant.ofEpochMilli(row.closedAt).atZone(zone).toLocalDate()

    private fun render(rows: List<LostEstimateRow>) {
        body.addView(geSignatureText("Rifiutati, oppure senza risposta fino alla scadenza. I solleciti si fermano da soli.", GeType.BODY))
        if (rows.isEmpty()) {
            body.addView(geEmptyState("Nessun preventivo perso", "Quelli rifiutati o scaduti compariranno qui."))
            return
        }
        val year = LocalDate.now(zone).year
        val current = rows.filter { closedOn(it).year == year }
        val value = current.sumOf { it.total.takeIf(Double::isFinite) ?: 0.0 }
        val top = LostEstimates.topReason(current)
        body.addView(geStatRow(
            geStatTile("Persi nel $year") { number, detail ->
                number.text = current.size.toString()
                detail.text = SimpleEstimatePricing.money(value)
            },
            geStatTile("Motivo più frequente") { text, detail ->
                text.text = top?.first ?: "—"
                detail.text = when (top?.second) { null -> "nessun motivo segnato"; 1 -> "1 volta"; else -> "${top.second} volte" }
            }
        ), geButtonParams(GeSpace.MD))

        section("Manca il motivo", rows.filter { it.reason.isBlank() })
        section("Quest'anno", current.filter { it.reason.isNotBlank() })
        section("Anni prima", rows.filter { it.reason.isNotBlank() && closedOn(it).year != year })
    }

    private fun section(title: String, rows: List<LostEstimateRow>) {
        if (rows.isEmpty()) return
        body.addView(geSectionLabel(title))
        rows.forEach { row ->
            val missing = row.reason.isBlank()
            body.addView(geStatusRow(name(row), detail(row), if (missing) "Perché?" else LostEstimates.shortReason(row.reason),
                if (missing) GeTone.DANGER else GeTone.NEUTRAL) { open(row) }, geButtonParams())
        }
    }

    private fun name(row: LostEstimateRow) = row.clientName.ifBlank { "Cliente non indicato" }
    private fun detail(row: LostEstimateRow) = listOf(row.title, SimpleEstimatePricing.money(row.total),
        (if (row.status == EstimateStatuses.REJECTED) "rifiutato il " else "scaduto il ") + closedOn(row).format(day))
        .filter { it.isNotBlank() }.joinToString(" · ")

    private fun open(row: LostEstimateRow) {
        var reason = LostEstimates.shortReason(row.reason).takeIf { it in LostEstimates.REASONS } ?: ""
        geBottomSheet(name(row), detail(row)) { content, sheet ->
            content.addView(geSectionLabel("Perché non è andato?"))
            content.addView(geFilterRow(LostEstimates.REASONS, reason) { reason = it })
            val note = geInput("Nota (facoltativa)", initial = LostEstimates.noteOf(row.reason))
            content.addView(note, geButtonParams())
            content.addView(gePrimaryButton("Salva il motivo") {
                if (reason.isBlank()) { toast("Scegli un motivo"); return@gePrimaryButton }
                val text = LostEstimates.reasonText(reason, note.text.toString())
                write({
                    EstimateStore(applicationContext).use { it.setLostReason(row.ge360Id, text) }
                    if (row.clientId.isNotBlank()) runCatching {
                        LostEstimatesFlow.note(applicationContext, row.clientId, "Preventivo ${row.number} non acquisito · motivo: $text")
                    }
                }) { sheet.dismiss(); load() }
            }, geButtonParams(GeSpace.MD))
            content.addView(geSecondaryButton("Riapri e risenti il cliente") {
                write({
                    val r = EstimateStore(applicationContext).use { it.reopenLost(row.ge360Id) }
                    if (r.clientGe360Id.isNotBlank()) ClientFlow.saveFollowUpSequence(this, ClientFlow.SentEstimate(r.clientGe360Id,
                        r.clientName, r.ge360Id, r.number, r.title, LocalDate.now(zone)))
                }) { sheet.dismiss(); toast("Di nuovo in attesa, valido altri 30 giorni"); load() }
            }, geButtonParams())
            content.addView(geSecondaryButton("Apri il preventivo") {
                sheet.dismiss()
                startActivity(SimpleEstimateActivity.newIntent(this, estimateId = row.ge360Id))
            }, geButtonParams())
        }.show()
    }

    private fun write(work: () -> Unit, done: () -> Unit) {
        if (busy) return
        busy = true
        geLoad(work) { result ->
            busy = false
            result.onSuccess { done() }.onFailure { toast("Non salvato: " + (it.message ?: "riprova")) }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
