package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.SiteDayPlanner.Kind
import it.edilmilan.ge360.attrezzi.CustomWorkPackStore
import it.edilmilan.ge360.attrezzi.JobResource
import it.edilmilan.ge360.attrezzi.ResourceKind
import it.edilmilan.ge360.attrezzi.ResourceRequest
import it.edilmilan.ge360.attrezzi.StandardWorkCatalog
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.centrocantiere.WorkflowTask
import it.edilmilan.ge360.galleria.GalleryPhases
import it.edilmilan.ge360.galleria.GalleryStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Passo 3 — legge e scrive per il carico e la fase di oggi, sugli archivi che
 * esistono gia': cantieri, checklist con le date (Piano lavorazioni), pacchetti
 * attrezzi, attrezzi del cantiere e richieste di materiale. Lo stato del carico
 * sta sugli attrezzi del cantiere, gli stessi della modalita' furgone: nessun
 * database nuovo. Solo le righe "tolte dalla lista" stanno nelle preferenze.
 */
internal object SiteDayStore {
    val ZONE: ZoneId = ZoneId.of("Europe/Rome")
    private const val PREFS = "ge360_site_day"
    private const val KEY_HIDDEN = "hidden"
    private val closed = setOf(JobsiteStore.STATUS_ARCHIVED, JobsiteStore.STATUS_COMPLETED)

    data class Read(val load: SiteDayPlanner.Load, val records: Map<String, JobsiteRecord>)

    fun today(): LocalDate = LocalDate.now(ZONE)

    private fun kindOf(kind: ResourceKind) = if (kind == ResourceKind.TOOL) Kind.TOOL else Kind.MATERIAL
    private fun kindOf(kind: Kind) = if (kind == Kind.TOOL) ResourceKind.TOOL else ResourceKind.MATERIAL

    fun plannerTask(t: WorkflowTask) = SiteDayPlanner.Task(t.ge360Id, t.phase, t.title, t.detail, t.status, t.workPackId,
        t.photoRequired, t.documentRequired, LiveRules.date(t.operationsDate), LiveRules.date(t.operationsEndDate), t.sortOrder)

    /** I cantieri aperti, con le voci della checklist e le loro date. */
    fun sites(context: Context): Pair<List<SiteDayPlanner.Site>, Map<String, JobsiteRecord>> {
        val jobs = JobsiteStore(context).use { it.list() }.filter { it.status !in closed && it.ge360Id.isNotBlank() }
        val sites = JobsiteWorkflowStore(context).use { store ->
            jobs.map { job ->
                SiteDayPlanner.Site(job.ge360Id, job.code, job.displayTitle(), job.clientName,
                    store.tasks(job.ge360Id).map(::plannerTask))
            }
        }
        return sites to jobs.associateBy { it.ge360Id }
    }

    fun packs(context: Context): Map<String, List<SiteDayPlanner.PackItem>> {
        val all = StandardWorkCatalog.packs + runCatching { CustomWorkPackStore(context).list().map { it.toWorkPack() } }.getOrDefault(emptyList())
        return all.associate { pack ->
            pack.id to pack.items.map { SiteDayPlanner.PackItem(kindOf(it.kind), it.name, it.unit, it.quantity, it.note) }
        }
    }

    fun hidden(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_HIDDEN, emptySet()).orEmpty().toSet()

    /** Il carico di [day] per tutti i cantieri aperti. */
    fun read(context: Context, day: LocalDate): Read {
        val (sites, records) = sites(context)
        val busy = sites.filter { s -> s.tasks.any { it.start != null } }
        val resources = mutableMapOf<String, List<SiteDayPlanner.Resource>>()
        val requests = mutableMapOf<String, List<SiteDayPlanner.Request>>()
        ToolsStore(context).use { tools ->
            for (s in busy) {
                resources[s.id] = tools.jobResources(s.id).map {
                    SiteDayPlanner.Resource(it.id, kindOf(it.kind), it.name, it.quantity, it.unit, it.status, it.note)
                }
                requests[s.id] = tools.requests(s.id).map {
                    SiteDayPlanner.Request(it.id, kindOf(it.kind), it.name, it.quantity, it.unit, it.status, it.note)
                }
            }
        }
        return Read(SiteDayPlanner.load(day, sites, packs(context), resources, requests, hidden(context)), records)
    }

    /**
     * Cambia lo stato di una riga. La riga diventa (o resta) un attrezzo del
     * cantiere con lo stato del furgone, cosi' la vede anche la modalita' furgone.
     */
    fun setState(context: Context, record: JobsiteRecord, line: SiteDayPlanner.Line, state: SiteDayPlanner.State) {
        ToolsStore(context).use { tools ->
            val existing = line.resourceId?.let { id -> tools.jobResources(record.ge360Id).firstOrNull { it.id == id } }
                ?: tools.jobResources(record.ge360Id).firstOrNull {
                    kindOf(it.kind) == line.kind && SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(line.name)
                }
            val row = existing ?: JobResource(jobsiteId = record.ge360Id, jobsiteCode = record.code,
                jobsiteTitle = record.displayTitle(), kind = kindOf(line.kind), name = line.name,
                quantity = line.quantity ?: 1.0, unit = line.unit,
                note = if (line.phase.isBlank()) "Carico di domani" else "Fase: " + line.phase)
            row.status = state.resourceStatus
            tools.saveJobResource(row)
        }
    }

    /** Toglie la riga dalla lista di questo cantiere (anche nei giorni dopo). Non cancella niente. */
    fun hide(context: Context, line: SiteDayPlanner.Line) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_HIDDEN, hidden(context) + line.key).apply()
    }

    /** Voce aggiunta a mano: torna in lista anche se era stata tolta. */
    fun addItem(context: Context, record: JobsiteRecord, kind: Kind, name: String, quantity: Double, unit: String,
                state: SiteDayPlanner.State, note: String) {
        val key = SiteDayPlanner.key(record.ge360Id, kind, name)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (key in hidden(context)) prefs.edit().putStringSet(KEY_HIDDEN, hidden(context) - key).apply()
        ToolsStore(context).use { tools ->
            val existing = tools.jobResources(record.ge360Id).firstOrNull {
                kindOf(it.kind) == kind && SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(name)
            }
            val row = existing ?: JobResource(jobsiteId = record.ge360Id, jobsiteCode = record.code,
                jobsiteTitle = record.displayTitle(), kind = kindOf(kind), name = name.trim(), note = note)
            row.quantity = quantity.coerceAtLeast(0.01)
            row.unit = unit.ifBlank { "pz" }
            row.status = state.resourceStatus
            tools.saveJobResource(row)
        }
    }

    /**
     * "Manca qualcosa?": la cosa diventa da comprare sul cantiere e finisce anche
     * tra le richieste di materiale, urgente, cosi' la vede chi va a comprare.
     */
    fun markMissing(context: Context, record: JobsiteRecord, phase: String, kind: Kind, name: String,
                    quantity: Double, unit: String) {
        addItem(context, record, kind, name, quantity, unit, SiteDayPlanner.State.TO_BUY, "Fase: $phase")
        ToolsStore(context).use { tools ->
            val open = tools.requests(record.ge360Id).any {
                SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(name) &&
                    it.status in setOf(ResourceRequest.REQUESTED, "Approvato", "Disponibile")
            }
            if (!open) tools.saveRequest(ResourceRequest(jobsiteId = record.ge360Id, jobsiteCode = record.code,
                jobsiteTitle = record.displayTitle(), kind = kindOf(kind), name = name.trim(),
                quantity = quantity.coerceAtLeast(0.01), unit = unit.ifBlank { "pz" },
                note = "Manca in cantiere · fase $phase", urgent = true, requestedBy = "Oggi in cantiere"))
        }
    }

    /** Riconosce le cose scritte a mano in «Serve in cantiere», tra tutte quelle dei pacchetti. */
    private const val NEED_NOTE = "Serve in cantiere"
    private val openRequests = setOf(ResourceRequest.REQUESTED, "Approvato", "Disponibile")

    fun knownNames(context: Context): Map<String, Kind> =
        packs(context).values.flatten().associate { SiteDayPlanner.normalize(it.name) to it.kind }

    /** Quello che serve ancora, piu' quello spuntato oggi (cosi' un tocco sbagliato si corregge). */
    fun needs(context: Context, siteId: String, day: LocalDate): List<JobResource> = ToolsStore(context).use { it.jobResources(siteId) }
        .filter { row ->
            val state = SiteDayPlanner.stateOf(row.status)
            if (state == SiteDayPlanner.State.ON_SITE) row.note == NEED_NOTE && Instant.ofEpochMilli(row.updatedAt).atZone(ZONE).toLocalDate() == day
            else row.note == NEED_NOTE || state == SiteDayPlanner.State.TO_BUY || state == SiteDayPlanner.State.MISSING
        }.sortedWith(compareBy({ needDone(it) }, { SiteDayPlanner.stateOf(it.status) != SiteDayPlanner.State.TO_BUY }, { SiteDayPlanner.normalize(it.name) }))

    fun needDone(row: JobResource): Boolean = SiteDayPlanner.stateOf(row.status) == SiteDayPlanner.State.ON_SITE

    fun addNeeds(context: Context, record: JobsiteRecord, needs: List<NeedsText.Need>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val back = needs.map { SiteDayPlanner.key(record.ge360Id, it.kind, it.name) }.toSet()
        prefs.edit().putStringSet(KEY_HIDDEN, hidden(context) - back).apply()
        ToolsStore(context).use { tools ->
            val present = tools.jobResources(record.ge360Id)
            needs.forEach { need ->
                val row = present.firstOrNull { SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(need.name) }
                    ?: JobResource(jobsiteId = record.ge360Id, jobsiteCode = record.code, jobsiteTitle = record.displayTitle(), kind = kindOf(need.kind), name = need.name)
                row.quantity = need.quantity
                row.unit = need.unit
                row.note = NEED_NOTE
                place(tools, row, if (need.buy) SiteDayPlanner.State.TO_BUY else SiteDayPlanner.State.TO_LOAD)
            }
        }
    }

    fun setNeed(context: Context, siteId: String, resourceId: Long, state: SiteDayPlanner.State) = ToolsStore(context).use { tools ->
        val row = tools.jobResources(siteId).firstOrNull { it.id == resourceId } ?: error("Voce non più in lista")
        // Anche una voce nata altrove, una volta toccata qui, resta visibile per oggi.
        row.note = NEED_NOTE
        place(tools, row, state)
    }

    fun removeNeed(context: Context, siteId: String, resourceId: Long) = ToolsStore(context).use { tools ->
        val row = tools.jobResources(siteId).firstOrNull { it.id == resourceId } ?: return@use
        requestsOf(tools, row).filter { it.status in openRequests }.forEach { it.status = "Annullato"; tools.saveRequest(it) }
        tools.deleteJobResource(row.id)
    }

    /** «Preso»: è sul furgone. Se era da comprare, anche la richiesta d'acquisto è chiusa come comprata. */
    fun taken(context: Context, row: JobResource, done: Boolean, buy: Boolean) = ToolsStore(context).use { tools ->
        if (!done) return@use place(tools, row, if (buy) SiteDayPlanner.State.TO_BUY else SiteDayPlanner.State.TO_LOAD)
        requestsOf(tools, row).filter { buy && it.status in openRequests }.forEach { it.status = "Comprato"; tools.saveRequest(it) }
        if (buy) { row.status = "Comprato"; tools.saveJobResource(row) } else place(tools, row, SiteDayPlanner.State.LOADED)
    }

    /** Rimette la voce com'era prima di un ordine a voce sbagliato. */
    fun restore(context: Context, before: JobResource) = ToolsStore(context).use { tools ->
        val now = tools.jobResources(before.jobsiteId).firstOrNull { it.ge360Id == before.ge360Id }
        val row = before.copy(id = now?.id ?: 0)
        if (SiteDayPlanner.stateOf(before.status).resourceStatus == before.status) place(tools, row, SiteDayPlanner.stateOf(before.status))
        else tools.saveJobResource(row)
    }

    private fun requestsOf(tools: ToolsStore, row: JobResource) =
        tools.requests(row.jobsiteId).filter { SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(row.name) }

    /** Lo stato dell'attrezzo e la richiesta d'acquisto dicono sempre la stessa cosa. */
    private fun place(tools: ToolsStore, row: JobResource, state: SiteDayPlanner.State) {
        row.status = state.resourceStatus
        tools.saveJobResource(row)
        val open = requestsOf(tools, row).filter { it.status in openRequests }
        when {
            state != SiteDayPlanner.State.TO_BUY -> open.forEach {
                it.status = if (state == SiteDayPlanner.State.ON_SITE) "Comprato" else "Annullato"
                tools.saveRequest(it)
            }
            open.isEmpty() -> tools.saveRequest(ResourceRequest(jobsiteId = row.jobsiteId, jobsiteCode = row.jobsiteCode, jobsiteTitle = row.jobsiteTitle,
                kind = row.kind, name = row.name, quantity = row.quantity, unit = row.unit, note = NEED_NOTE, urgent = true, requestedBy = NEED_NOTE))
            else -> open.first().let { it.quantity = row.quantity; it.unit = row.unit; tools.saveRequest(it) }
        }
    }

    /** Comprato da un'altra lista: resta da portare in cantiere. */
    fun bought(tools: ToolsStore, request: ResourceRequest, bought: Boolean) = tools.jobResources(request.jobsiteId)
        .filter { SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(request.name) }.forEach { row ->
            val state = SiteDayPlanner.stateOf(row.status)
            if (bought && state == SiteDayPlanner.State.TO_BUY) { row.status = "Comprato"; tools.saveJobResource(row) }
            else if (!bought && row.status == "Comprato") { row.status = SiteDayPlanner.State.TO_BUY.resourceStatus; tools.saveJobResource(row) }
        }

    /** Foto del cantiere scattate oggi (le scansioni di documenti non contano). */
    fun photosToday(context: Context, siteId: String, day: LocalDate): Int =
        GalleryStore(context).use { store ->
            store.list(siteId).count {
                it.phase != GalleryPhases.DOCUMENTS && Instant.ofEpochMilli(it.createdAt).atZone(ZONE).toLocalDate() == day
            }
        }

    /** Segna fatta o da fare una voce della checklist, con lo stesso controllo di revisione del Centro cantiere. */
    fun setTaskDone(context: Context, siteId: String, taskId: String, done: Boolean) {
        JobsiteWorkflowStore(context).use { store ->
            val task = store.tasks(siteId).firstOrNull { it.ge360Id == taskId } ?: error("Voce non più presente: aggiorna")
            store.updateStatus(task, if (done) WorkflowStatuses.DONE else WorkflowStatuses.TODO)
        }
    }
}
