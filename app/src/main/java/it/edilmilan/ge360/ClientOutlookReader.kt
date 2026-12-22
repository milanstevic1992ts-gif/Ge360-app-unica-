package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.cantieri.JobsiteMilestone
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.core.common.ClientOutlook
import it.edilmilan.ge360.core.common.ClientStory
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.spese.FinanceStore
import java.time.Instant
import java.time.LocalDate

/** Legge cantieri, soldi e promesse per la scheda cliente. Solo lettura, fuori dal thread della schermata. */
internal object ClientOutlookReader {
    const val PROMISE_PREFIX = "Promesso a "
    private val open = setOf(JobsiteStore.STATUS_SCHEDULED, JobsiteStore.STATUS_ACTIVE, JobsiteStore.STATUS_PAUSED)
    private val worked = open + setOf(JobsiteStore.STATUS_COMPLETED, JobsiteStore.STATUS_ARCHIVED)

    fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(DealReader.zone).toLocalDate()

    /** Prima quelli aperti, poi i piu' recenti. */
    fun jobs(context: Context, records: List<JobsiteRecord>): List<ClientOutlook.Job> =
        records.filter { it.status in worked && it.ge360Id.isNotBlank() }
            .sortedWith(compareByDescending<JobsiteRecord> { it.status in open }.thenByDescending { it.updatedAt })
            .map { job(context, it) }

    private fun job(context: Context, site: JobsiteRecord): ClientOutlook.Job {
        val (progress, milestones) = JobsiteStore(context).use { jobs ->
            JobsiteWorkflowStore(context).use { PaymentRatesSync.progress(jobs, it, site.ge360Id) } to jobs.milestones(site.ge360Id)
        }
        val (quote, changes) = LiveJobsite.contract(context, site.ge360Id)
        val summary = FinanceStore(context).use { it.jobsiteSummary(site.ge360Id) }
        val board = JobsiteMoneyBoard.calculate(quote?.let { Money.cents(it.finalTotal) }, changes.map { it.amount to it.accepted },
            Money.cents(summary.income), Money.cents(summary.expense))
        val closed = site.status !in open
        return ClientOutlook.Job(site.ge360Id, site.displayTitle(), !closed, site.status == JobsiteStore.STATUS_ACTIVE,
            progress, JobsiteFinalReport.date(site.startDate),
            JobsiteFinalReport.date(site.targetEndDate) ?: if (closed) date(site.updatedAt) else null,
            changes.mapNotNull { it.pending }.map { ClientOutlook.Extra(it.work, it.amount, date(it.created)) },
            milestones.filter { it.status == JobsiteMilestone.STATUS_REQUESTED }.map { ClientOutlook.Payment(it.title, date(it.updatedAt)) },
            board.total, board.paid, board.margin)
    }

    fun promises(agenda: List<AgendaEntry>): List<ClientOutlook.Promise> =
        agenda.filter { it.kind == AgendaEntry.TASK && it.title.startsWith(PROMISE_PREFIX) && it.dueAt > 0 }.map {
            ClientOutlook.Promise(it.title.substringAfter(": "), date(it.dueAt), if (it.completed) date(it.updatedAt) else null)
        }

    /** Come sono finiti gli altri preventivi dello stesso tipo. Varianti ed extra non sono nuove vendite. */
    fun similar(context: Context, workType: String, except: Set<String>): List<ClientStory.Outcome> {
        if (workType.isBlank()) return emptyList()
        val rows = EstimateStore(context).use { it.dashboardRows() }
            .filter { it.workType.trim().equals(workType.trim(), true) && it.ge360Id !in except }
            .map { it.ge360Id to ClientStory.outcome(it.status) }
            .filter { it.second in setOf(ClientStory.Outcome.WON, ClientStory.Outcome.REJECTED, ClientStory.Outcome.EXPIRED) }
        return EstimateLifecycleStore(context).use { links -> rows.filter { links.relationForChild(it.first) == null }.map { it.second } }
    }
}
