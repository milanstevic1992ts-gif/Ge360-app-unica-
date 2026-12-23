package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.attrezzi.JobResource
import it.edilmilan.ge360.cantieri.JobsiteMilestone
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteNote
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.centrocantiere.WorkflowTask
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.giornata.DailyReport
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.PersonnelRecord
import it.edilmilan.ge360.giornata.dailyRateSnapshot
import it.edilmilan.ge360.giornata.defaultDailyRateFor
import it.edilmilan.ge360.giornata.deleteLaborDayEntry
import it.edilmilan.ge360.giornata.hasTimedSessionForDay
import it.edilmilan.ge360.giornata.laborDayEntry
import it.edilmilan.ge360.giornata.laborDayUserNote
import it.edilmilan.ge360.giornata.saveLaborDayEntry
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.FirStore
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.time.LocalDate

/** Un giorno di un cantiere: lavori, squadra, spese, foto. Usa gli archivi che esistono gia'. */
internal object JobsiteDayStore {
    /** [hours] null = non ancora segnato. [timer]: ore registrate col timer, qui non si cambiano. */
    data class Person(val record: PersonnelRecord, val hours: Double?, val timer: Boolean, val planned: Boolean, val rated: Boolean, val note: String = "")
    data class Cost(val title: String, val detail: String, val cents: Long?, val paid: Boolean)
    data class Read(
        val live: LiveDataSet, val site: SiteDayPlanner.Site, val focus: JobsiteToday.Focus, val people: List<Person>,
        val costs: List<Cost>, val photos: Int, val openTodos: Int, val alerts: List<JobsiteToday.Alert>,
        val doneToday: List<String>, val nextDay: LocalDate?, val nextPhases: List<SiteDayPlanner.PhaseDay>,
        val load: SiteDayPlanner.SiteLoad?, val buy: List<String>, val report: DailyReport?,
        val needs: List<JobResource>, val notes: List<JobsiteNote>, val todos: List<SiteDayPlanner.Task>
    ) {
        val closed: Boolean get() = report?.closed == true
        /** Motivo, se la giornata e' stata segnata come non lavorata. */
        val idle: String? get() = report?.takeIf { it.closed }?.let { JobsiteToday.idleReason(it.issues) }
        /** Con lavori spuntati o presenze la giornata e' stata lavorata: il tasto non serve. */
        val canBeIdle: Boolean get() = !closed && doneToday.isEmpty() && people.none { it.timer || (it.hours ?: 0.0) > 0 }
        val spent: Long get() = costs.filter { it.paid }.sumOf { it.cents ?: 0L }
    }

    fun read(context: Context, id: String, day: LocalDate = SiteDayStore.today()): Read {
        val live = LiveJobsite.read(context, id)
        val job = live.site
        val from = day.atStartOfDay(SiteDayStore.ZONE).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(SiteDayStore.ZONE).toInstant().toEpochMilli()
        val (tasks, doneIds) = JobsiteWorkflowStore(context).use { it.tasks(id) to it.operationsCompletedIds(id, from, until) }
        val notes = JobsiteWorkflowStore(context).use { it.notes(id) }
        val needs = SiteDayStore.needs(context, id, day)
        val site = site(job, tasks)
        val focus = JobsiteToday.focus(site, day)
        val todos = tasks.filter { JobsiteTodoPolicy.isTodo(it) && JobsiteTodoPolicy.isOpen(it) }
        val supplies = PhaseSuppliesStore.read(context, id, day)
        val buy = PhaseSuppliesStore.toBuy(context, supplies)
        val works = JobsiteToday.works(site).tasks
        val alerts = JobsiteToday.alerts(JobsiteToday.Facts(
            late = focus.late.size,
            rates = live.milestones.filter { it.status == JobsiteMilestone.STATUS_TO_REQUEST || it.status == JobsiteMilestone.STATUS_PLANNED }
                .map { JobsiteToday.RateFact(it.title, LiveRules.euro(Money.cents(it.amount)), it.status == JobsiteMilestone.STATUS_TO_REQUEST, PaymentRates.threshold(it.note)) },
            progress = live.progress,
            firOpen = FirStore(context).use { it.summary(id).open },
            buy = others(buy, needs),
            todos = todos.filter { JobsiteTodoPolicy.urgent(it, day) }.map { it.title },
            pendingExtras = live.changes.count { it.pending != null },
            allDone = works.isNotEmpty() && works.all { it.done }))
        val nextDay = JobsiteToday.nextWorkDay(site, day)
        val report = DailyStore(context).use { it.report(id, day.toString()) }
        return Read(live, site, focus, people(context, id, day), costs(context, id, day, from, until), SiteDayStore.photosToday(context, id, day), todos.size,
            alerts, tasks.filter { it.ge360Id in doneIds && it.status == WorkflowStatuses.DONE }.map { it.title }, nextDay,
            nextDay?.let { date -> SiteDayPlanner.phasesOn(JobsiteToday.works(site), date).filterNot { it.done } }.orEmpty(),
            nextDay?.let { date -> SiteDayStore.read(context, date).load.sites.firstOrNull { it.site.id == id } }, buy, report,
            needs, notes, todos.map(SiteDayStore::plannerTask).sortedBy { it.start ?: LocalDate.MAX })
    }

    /** Gli acquisti che non sono gia' scritti in «Serve in cantiere». */
    fun others(buy: List<String>, needs: List<JobResource>): List<String> {
        val shown = needs.map { PhaseSupplies.key(PhaseSupplies.packName(it.name)) }.toSet()
        return buy.filter { PhaseSupplies.key(it) !in shown }
    }

    private fun site(job: JobsiteRecord, tasks: List<WorkflowTask>) = SiteDayPlanner.Site(job.ge360Id, job.code, job.displayTitle(),
        job.clientName, tasks.map(SiteDayStore::plannerTask))

    fun people(context: Context, id: String, day: LocalDate): List<Person> = DailyStore(context).use { store ->
        store.ensurePersonnelCatalog()
        val planned = store.assignments(day, day, jobsiteId = id).map { it.personnelId }.toSet()
        store.personnel(activeOnly = true).map { person ->
            val entry = store.laborDayEntry(person, id, day)
            Person(person, entry?.let { it.durationMinutes() / 60.0 }, store.hasTimedSessionForDay(person, id, day),
                person.ge360Id in planned, entry != null || store.defaultDailyRateFor(person) > 0,
                entry?.laborDayUserNote().orEmpty())
        }
    }

    /** Spese del giorno, piu' i documenti scansionati oggi che non sono ancora diventati una spesa. */
    private fun costs(context: Context, id: String, day: LocalDate, from: Long, until: Long): List<Cost> {
        val rows = FinanceStore(context).use { it.forJobsite(id) }.filter { it.type == FinanceType.EXPENSE && it.date == day.toString() }
            .map { Cost(it.note.ifBlank { it.category }, it.category, Money.cents(it.amount), true) }
        val documents = DocumentStore(context).use { it.forJobsite(id) }
            .filter { it.expenseGe360Id.isBlank() && (it.documentDate == day.toString() || it.createdAt in from until until) }
            .map { Cost("${it.type} ${it.supplier}".trim(), "Scansionato, non ancora tra le spese", it.totalAmount?.let { total -> Money.cents(total) }, false) }
        return rows + documents
    }

    /** Mezza, intera o assente. La paga gia' registrata quel giorno e la nota restano come sono; [work] cambia solo il lavoro. */
    fun setPresence(context: Context, job: JobsiteRecord, person: PersonnelRecord, day: LocalDate, hours: Double,
                    works: List<String> = emptyList(), work: String? = null) {
        DailyStore(context).use { store ->
            val entry = store.laborDayEntry(person, job.ge360Id, day)
            if (hours <= 0.0) {
                if (entry != null) check(store.deleteLaborDayEntry(entry.id)) { "Presenza non tolta: aggiorna" }
            } else store.saveLaborDayEntry(job, person, day, hours,
                entry?.dailyRateSnapshot()?.takeIf { it > 0 } ?: store.defaultDailyRateFor(person),
                entry?.laborDayUserNote().orEmpty().let { note -> if (work == null) note else JobsiteToday.withWork(note, works, work) })
        }
    }

    /**
     * Giornata saltata: chiude il rapportino con il motivo e sposta i lavori rimasti di [days]
     * giorni lavorativi, con la fine prevista e le date delle rate ancora da raggiungere.
     * Restituisce false se i lavori sono spostati ma fine o rate no.
     */
    fun closeIdle(context: Context, read: Read, day: LocalDate, line: String, days: Int): Boolean {
        val job = read.live.site
        val id = job.ge360Id
        val moves = JobsiteToday.shift(read.site, day, days)
        // Prima il rapportino: e' quello che impedisce di spostare due volte. Se lo spostamento fallisce, torna com'era.
        val old = DailyStore(context).use { store ->
            val old = store.report(id, day.toString())
            check(old?.closed != true) { "Giornata già chiusa" }
            val base = old ?: DailyReport(jobsiteId = id, jobsiteCode = job.code, jobsiteTitle = job.displayTitle(), workDate = day.toString())
            store.saveReviewedReport(base.copy(issues = JobsiteToday.merge(base.issues, listOf(line)), closed = true), old)
            old
        }
        try {
            if (moves.isNotEmpty()) JobsiteWorkflowStore(context).use { it.shiftTasks(id, moves.associate { m -> m.task.id to (m.start to m.end) }, line) }
        } catch (error: Exception) {
            DailyStore(context).use { store ->
                val now = store.report(id, day.toString())
                if (now != null) store.saveReviewedReport(now.copy(issues = old?.issues.orEmpty(), closed = false), now)
            }
            throw error
        }
        if (moves.isEmpty()) return true
        return follow(context, id, day) { JobsiteToday.addWorkdays(it, days) }
    }

    /** Fine prevista e rate del preventivo non ancora raggiunte seguono i lavori. Le rate scritte a mano no. */
    private fun follow(context: Context, id: String, from: LocalDate, map: (LocalDate) -> LocalDate): Boolean = runCatching {
        JobsiteStore(context).use { store ->
            val fresh = requireNotNull(store.getByGe360Id(id))
            fun moved(raw: String) = LiveRules.date(raw)?.takeIf { !it.isBefore(from) }?.let { old -> map(old).takeIf { it != old } }
            moved(fresh.targetEndDate)?.let { fresh.targetEndDate = it.toString(); store.save(fresh) }
            store.milestones(id).filter { it.status == JobsiteMilestone.STATUS_PLANNED && PaymentRates.threshold(it.note) != null }.forEach { rate ->
                moved(rate.dueDate)?.let { store.saveMilestone(rate.copy(dueDate = it.toString())) }
            }
        }
    }.isSuccess

    /** Sposta i lavori di un cantiere perche' sono cambiati i giorni liberi. Legge le date al momento. */
    fun moveForClosure(context: Context, id: String, from: LocalDate, reason: String, map: (LocalDate) -> LocalDate): Boolean {
        val moves = JobsiteWorkflowStore(context).use { store ->
            val site = SiteDayPlanner.Site(id, "", "", "", store.tasks(id).map(SiteDayStore::plannerTask))
            JobsiteToday.remap(site, from, map).also { rows ->
                if (rows.isNotEmpty()) store.shiftTasks(id, rows.associate { it.task.id to (it.start to it.end) }, reason)
            }
        }
        return moves.isEmpty() || follow(context, id, from, map)
    }

    /** Chiude la giornata nel rapportino del cantiere. Rifarlo aggiunge solo le novita'. */
    fun close(context: Context, read: Read, day: LocalDate) {
        val job = read.live.site
        DailyStore(context).use { store ->
            val old = store.report(job.ge360Id, day.toString())
            val base = old ?: DailyReport(jobsiteId = job.ge360Id, jobsiteCode = job.code, jobsiteTitle = job.displayTitle(), workDate = day.toString())
            store.saveReviewedReport(base.copy(
                doneToday = JobsiteToday.merge(base.doneToday, read.doneToday),
                nextSteps = JobsiteToday.merge(base.nextSteps, read.nextPhases.flatMap { phase -> phase.tasks.filterNot { it.done }.map { it.title } }),
                materialsNeeded = JobsiteToday.merge(base.materialsNeeded, read.buy),
                closed = true), old)
        }
    }
}
