package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.attrezzi.JobResource
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkflowSources
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.centrocantiere.WorkflowTask
import it.edilmilan.ge360.core.common.WorkCalendar
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Le commissioni dettate, unite alle liste dei cantieri. Mai sul thread principale. */
internal object ErrandStore {
    private const val PREFS = "ge360_errands"
    private const val DUE = "due"
    /** I promemoria senza cantiere, gli stessi della Home e dell'Agenda. */
    const val GENERAL = "__ge360_home_general__"
    private val closed = setOf(JobsiteStore.STATUS_ARCHIVED, JobsiteStore.STATUS_COMPLETED)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun sites(context: Context): List<JobsiteRecord> = JobsiteStore(context).use { it.list() }
        .filter { it.ge360Id.isNotBlank() && it.status !in closed }.sortedByDescending { it.status == JobsiteStore.STATUS_ACTIVE }

    fun label(site: JobsiteRecord): String = site.address.trim().ifEmpty { site.displayTitle() }

    @Synchronized fun plan(context: Context, ids: List<String>, due: LocalDate?) {
        val saved = Errands.decode(prefs(context).getString(DUE, null))
        check(prefs(context).edit().putString(DUE, Errands.encode(saved + ids.associateWith { due?.toString().orEmpty() })).commit()) { "Promemoria non salvato" }
    }

    @Synchronized fun forget(context: Context, ids: Collection<String>) {
        val saved = Errands.decode(prefs(context).getString(DUE, null))
        prefs(context).edit().putString(DUE, Errands.encode(saved - ids.toSet())).commit()
    }

    /** Quelle aperte, più quelle spuntate oggi: così un tocco sbagliato si corregge. */
    fun list(context: Context, today: LocalDate = SiteDayStore.today()): List<Errands.Item> {
        val saved = Errands.decode(prefs(context).getString(DUE, null))
        if (saved.isEmpty()) return emptyList()
        val sites = sites(context)
        val out = mutableListOf<Errands.Item>()
        val gone = saved.keys.toMutableSet()
        fun fresh(at: Long) = Instant.ofEpochMilli(at).atZone(SiteDayStore.ZONE).toLocalDate() == today
        ToolsStore(context).use { tools ->
            JobsiteWorkflowStore(context).use { work ->
                (sites.map { it.ge360Id to label(it) } + (GENERAL to "")).forEach { (id, name) ->
                    if (id != GENERAL) tools.jobResources(id).filter { it.ge360Id in saved }.forEach { row ->
                        val done = taken(row)
                        if (done && !fresh(row.updatedAt)) return@forEach
                        gone -= row.ge360Id
                        val amount = if (row.quantity == 1.0 && row.unit == "pz") "" else SiteDayPlanner.number(row.quantity) + " " + row.unit
                        out += Errands.Item(row.ge360Id, id, name, row.name, amount,
                            if (SiteDayPlanner.stateOf(row.status).let { it == SiteDayPlanner.State.TO_BUY || it == SiteDayPlanner.State.MISSING } || row.status == "Comprato") Errands.Kind.BUY else Errands.Kind.BRING,
                            date(saved[row.ge360Id]), done)
                    }
                    work.tasks(id).filter { it.ge360Id in saved && it.status != WorkflowStatuses.NOT_NEEDED }.forEach { task ->
                        val done = task.status == WorkflowStatuses.DONE
                        if (done && !fresh(task.updatedAt)) return@forEach
                        gone -= task.ge360Id
                        out += Errands.Item(task.ge360Id, id, name, task.title, "", Errands.Kind.TODO, date(saved[task.ge360Id]), done)
                    }
                }
            }
        }
        // Tolte, chiuse o finite altrove: non si ricordano più.
        if (gone.isNotEmpty()) forget(context, gone)
        return out
    }

    private fun date(raw: String?) = raw?.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    /** Preso, comprato o già là: per Jarvis è fatta. */
    private fun taken(row: JobResource) = row.status in setOf("In furgone", "In cantiere", "Comprato", "Consegnato", "Rientrato")

    fun setDone(context: Context, item: Errands.Item, done: Boolean) {
        if (item.kind == Errands.Kind.TODO) return JobsiteWorkflowStore(context).use { store ->
            val task = store.tasks(item.siteId).firstOrNull { it.ge360Id == item.id } ?: error("Voce non più in lista")
            store.updateStatus(task, if (done) WorkflowStatuses.DONE else WorkflowStatuses.TODO)
        }
        val row = ToolsStore(context).use { it.jobResources(item.siteId) }.firstOrNull { it.ge360Id == item.id } ?: error("Voce non più in lista")
        SiteDayStore.taken(context, row, done, item.kind == Errands.Kind.BUY)
    }

    /** «Non ancora»: domani, o il primo giorno di lavoro. */
    fun later(context: Context, items: List<Errands.Item>, today: LocalDate = SiteDayStore.today()): LocalDate {
        val next = WorkCalendar.nextWorkday(today.plusDays(1))
        plan(context, items.map { it.id }, next)
        return next
    }

    /** Senza cantiere: sta nei Promemoria della Home e in Agenda. */
    fun general(context: Context, title: String, due: LocalDate?): WorkflowTask {
        val task = WorkflowTask(ge360Id = UUID.randomUUID().toString(), jobsiteId = GENERAL, workType = "Generale", templateId = "dashboard-reminder:" + (due?.toString() ?: "persistent"),
            phase = "Promemoria generale", sortOrder = 1_000_000 + (System.currentTimeMillis() % 900_000L).toInt(), title = title, detail = "Dettato a Jarvis", source = WorkflowSources.MANUAL)
        JobsiteWorkflowStore(context).use { it.saveConfirmedJarvisReminder(task) }
        return task
    }

    fun todos(context: Context, siteId: String): List<WorkflowTask> = JobsiteWorkflowStore(context).use { it.tasks(siteId) }
        .filter { JobsiteTodoPolicy.isOpen(it) && (JobsiteTodoPolicy.isTodo(it) || siteId == GENERAL) }
}
