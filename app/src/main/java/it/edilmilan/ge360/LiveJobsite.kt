package it.edilmilan.ge360

import android.app.Activity
import android.content.Context
import android.widget.LinearLayout
import android.widget.Toast
import it.edilmilan.ge360.cantieri.*
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.clienti.*
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.galleria.*
import it.edilmilan.ge360.giornata.*
import it.edilmilan.ge360.preventivi.*
import it.edilmilan.ge360.scanner.*
import it.edilmilan.ge360.spese.*
import java.time.*

internal data class LiveChange(val id: String, val title: String, val amount: Long, val detail: String,
                              val accepted: Boolean, val pending: SiteExtra? = null)
internal data class Movement(val at: Long, val title: String, val detail: String, val amount: Long? = null)
internal data class LiveDataSet(
    val site: JobsiteRecord, val today: LocalDate, val progress: Int?, val phases: String,
    val done: String?, val next: String?, val quote: EstimateRecord?, val changes: List<LiveChange>,
    val board: JobsiteMoneyBoard, val milestones: List<JobsiteMilestone>, val client: ClientRecord?,
    val delta: Int?, val last: ClientInteraction?, val recent: List<Movement>, val photos: List<GalleryPhoto>,
    val receipts: Map<String, FinanceRecord>, val labor: Long, val laborHours: Double,
    val recentMoney: List<Movement>
)

internal class LiveJobsite(
    val screen: Activity, private val body: LinearLayout, val id: String,
    private val page: String = JobsiteFlow.MONEY,
    /** Chi ospita le azioni in un'altra schermata si aggiorna da solo. */
    private val onChanged: (() -> Unit)? = null
) {
    val context: Context = screen.applicationContext
    private var generation = 0
    private var saving = false
    /** Stato della pagina che deve restare dopo ogni aggiornamento. */
    val toggled = mutableSetOf<String>()
    var archiveKind: String? = null
    var archiveQuery = ""
    /** Quello che stai scrivendo in «Serve in cantiere»: non si perde se la pagina si ridisegna. */
    var needsDraft = ""
    fun alert(text: String) = Toast.makeText(screen, text, Toast.LENGTH_LONG).show()

    fun <T> write(work: () -> T, success: (T) -> Unit) {
        if (saving) return
        saving = true
        screen.geLoad(work) { result ->
            saving = false
            if (screen.geIsAlive()) {
                result.onSuccess(success).onFailure { alert(it.message ?: "Salvataggio non riuscito") }
                refresh()
            }
        }
    }

    fun reload() = refresh()

    /** Passa a un'altra scheda dello stesso cantiere. */
    fun openPage(value: String) { (screen as? JobsiteHubActivity)?.showPage(value) }

    private fun refresh() {
        if (onChanged != null) return onChanged.invoke()
        if (body.childCount == 0) body.addView(screen.geSignatureText("Un attimo…", GeType.BODY))
        when (page) {
            JobsiteFlow.TODAY -> show({ JobsiteDayStore.read(context, id) }) { renderToday(body, it) }
            JobsiteFlow.PHASES -> show({ JobsitePhasesRead.read(context, id) }) { renderPhases(body, it) }
            JobsiteFlow.FILES -> show({ JobsiteArchiveRead.read(context, id) }) { renderArchive(body, it) }
            else -> show({ read(context, id) }) { renderMoney(body, it) }
        }
    }

    private fun <T> show(work: () -> T, draw: (T) -> Unit) {
        val token = ++generation
        screen.geLoad(work) { result ->
            if (screen.geIsAlive() && token == generation && body.tag === this) {
                body.removeAllViews()
                result.onSuccess(draw).onFailure {
                    body.addView(screen.geEmptyState("Pagina non disponibile", it.message ?: "Archivi non leggibili", "Riprova") { refresh() })
                }
            }
        }
    }

    companion object {
        val zone: ZoneId = ZoneId.of("Europe/Rome")
        fun mount(screen: Activity, body: LinearLayout, id: String, page: String) {
            val view = body.tag as? LiveJobsite ?: LiveJobsite(screen, body, id, page).also { body.tag = it }
            view.refresh()
        }

        private val accepted = setOf(EstimateStatuses.ACCEPTED, EstimateStatuses.IN_PROGRESS, EstimateStatuses.COMPLETED)
        fun contract(context: Context, id: String): Pair<EstimateRecord?, List<LiveChange>> =
            EstimateStore(context).use { store ->
                EstimateLifecycleStore(context).use lifecycle@{ history ->
                    val all = store.forJobsite(id)
                    val links = all.flatMap { store.linkedDocuments(it.ge360Id) }
                        .associateBy { it.child }
                    val base = all.singleOrNull { row ->
                        val type = links[row.ge360Id]?.type ?: history.relationForChild(row.ge360Id)?.type
                        row.status in accepted && type !in setOf(EstimateRelationTypes.EXTRA, EstimateRelationTypes.VARIANT)
                    } ?: return@lifecycle null to emptyList<LiveChange>()
                    val changes = all.mapNotNull { child ->
                        val link = links[child.ge360Id]
                        val legacy = history.relationForChild(child.ge360Id)
                        val type = link?.type ?: legacy?.type
                        if ((link?.parent ?: legacy?.parentGe360Id) != base.ge360Id ||
                            type == EstimateRelationTypes.REVISION) null
                        else LiveChange(child.ge360Id, child.title.ifBlank { child.number }, Money.cents(child.finalTotal),
                            "$type · ${child.status}", child.status in accepted)
                    } + history.extras(base.ge360Id).filter { it.site == id }.map { row ->
                        val agreement = when {
                            row.confirmed == 0L -> "In attesa di conferma"
                            row.method == SiteExtra.CHAT -> "WhatsApp · ${stampText(row.confirmed)}"
                            else -> row.method
                        }
                        LiveChange(row.id, row.work, row.amount, listOf(agreement, row.reason)
                            .filter { it.isNotBlank() }.joinToString(" · "), row.confirmed > 0, row.takeIf { it.confirmed == 0L })
                    }
                    base to changes
                }
            }

        fun read(context: Context, id: String): LiveDataSet {
            require(id.isNotBlank())
            val today = LocalDate.now(zone)
            val (site, progress, milestones) = JobsiteStore(context).use { jobs ->
                val row = requireNotNull(jobs.getByGe360Id(id))
                val percent = JobsiteWorkflowStore(context).use { PaymentRatesSync.progress(jobs, it, id) }
                // Prima di mostrare i SAL: le rate che hanno raggiunto la soglia diventano «Da richiedere».
                PaymentRatesSync.sync(jobs, id, percent)
                Triple(row, percent, jobs.milestones(id))
            }
            val (quote, changes) = contract(context, id)
            val (client, delta, last) = ClientStore(context).use { store ->
                val person = if (site.clientGe360Id.isNotBlank()) store.getByGe360Id(site.clientGe360Id)
                    else site.clientId.takeIf { it > 0 }?.let { store.get(it) }
                Triple(person, person?.let { store.pulseChange(it.id, ZonedDateTime.now(zone).minusDays(7).toInstant().toEpochMilli()) },
                    person?.let { store.interactions(it.id, 1).firstOrNull() })
            }
            val moves = mutableListOf<Movement>()
            val (summary, rows) = FinanceStore(context).use { it.jobsiteSummary(id) to it.forJobsite(id) }
            val board = JobsiteMoneyBoard.calculate(quote?.let { Money.cents(it.finalTotal) },
                changes.map { it.amount to it.accepted }, Money.cents(summary.income), Money.cents(summary.expense))
            fun stamp(date: String, at: Long) = LiveRules.date(date)?.atTime(
                Instant.ofEpochMilli(at).atZone(zone).toLocalTime())?.atZone(zone)?.toInstant()?.toEpochMilli() ?: at
            val docs = DocumentStore(context).use { it.forJobsite(id) }
            val linked = docs.map { it.expenseGe360Id }.filter { it.isNotBlank() }.toSet()
            for (row in rows.filterNot { it.ge360Id in linked }) {
                moves += Movement(stamp(row.date, row.createdAt), if (row.type == FinanceType.INCOME) "Incasso" else "Spesa",
                    row.note.ifBlank { row.category }, Money.cents(row.amount))
            }
            for (doc in docs) moves += Movement(stamp(doc.documentDate, doc.createdAt),
                "${doc.type} ${doc.supplier}", doc.documentNumber, doc.totalAmount?.let { Money.cents(it) })
            FirStore(context).use { store ->
                for (fir in store.forJobsite(id)) moves += Movement(stamp(fir.issueDate, fir.createdAt),
                    "FIR ${fir.firNumber}", fir.wasteDescription)
            }
            val gallery = GalleryStore(context).use { it.list(id) }
            for (photo in gallery) moves += Movement(photo.createdAt, "Foto · ${photo.phase.lowercase()}", photo.note)
            val archive = GalleryArchive(context)
            val photos = gallery.filter { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() == today &&
                it.localUri.startsWith("content://") && it.phase != GalleryPhases.DOCUMENTS && archive.readable(it.localUri) }
            val lines = JobsiteWorkflowStore(context).use { store ->
                for (note in store.notes(id)) moves += Movement(note.createdAt, "Nota", note.text)
                store.tasks(id)
            }
            val active = lines.filter { it.status == WorkflowStatuses.TODO || it.status == WorkflowStatuses.IN_PROGRESS }
            fun start(line: WorkflowTask) = LiveRules.date(line.operationsDate)
            fun end(line: WorkflowTask) = LiveRules.date(line.operationsEndDate) ?: start(line)
            fun phases(day: LocalDate) = active.filter { line ->
                val from = start(line)
                val to = end(line)
                from != null && to != null && day in from..to
            }.joinToString(", ") { it.title }.ifBlank { "nessuna fase datata" }
            val timeline = if (active.none { start(it) != null }) "Date fasi da completare"
                else "Oggi · ${phases(today)}\nDomani · ${phases(today.plusDays(1))}"
            val (labor, laborHours) = DailyStore(context).use {
                Money.cents(it.laborCostForJobsite(id)) to it.totalMinutesForJobsite(id) / 60.0
            }
            return LiveDataSet(site, today, progress, timeline,
                lines.filter { it.status == WorkflowStatuses.DONE }.maxByOrNull { it.updatedAt }?.title,
                active.filter { start(it)?.isAfter(today) == true }.minByOrNull { start(it)!! }?.title,
                quote, changes, board, milestones, client, delta, last,
                moves.sortedByDescending { it.at }.take(5), photos, rows.associateBy { it.ge360Id }, labor, laborHours,
                moves.filter { it.amount != null }.sortedByDescending { it.at }.take(5))
        }
    }
}
