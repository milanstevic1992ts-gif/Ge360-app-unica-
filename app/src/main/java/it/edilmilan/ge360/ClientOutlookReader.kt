package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.cantieri.JobsiteMilestone
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.clienti.ClientFactualEventV1
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientCheckIn
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientOutlook
import it.edilmilan.ge360.core.common.ClientProfile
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

    /** Le righe scritte dall'app (temperatura cambiata a mano, esito del preventivo) non sono contatti. */
    private val CONTACT_KINDS = setOf("Primo contatto", "Telefonata", "Messaggio", "Sopralluogo", "Lavori in corso",
        "Richiesta cliente", "Problema segnalato", "Apprezzamento espresso", "Consegna", "Follow-up")

    /** La persona e i giorni in cui e' stata sentita; le promesse le aggiunge chi legge l'agenda. */
    fun person(client: ClientRecord, facts: List<ClientFactualEventV1>, reactions: List<Pair<Long, ClientMind.Reaction>>,
               mind: List<ClientMind.Seen>): Pair<ClientOutlook.Person, Int> {
        val touched = (facts.filter { it.kind in CONTACT_KINDS }.map { it.occurredAt } + reactions.map { it.first }).map(::date).distinct()
        return ClientOutlook.Person(ClientProfile.decode(client.profile), mind, ClientMind.mood(reactions.map { it.second }),
            touched.maxOrNull(), ClientOutlook.contestedAt(reactions)?.let(::date)) to touched.size
    }

    /** Una promessa a un cliente: Oggi la mostra sempre e apre la sua scheda. */
    fun isPromise(entry: AgendaEntry?): Boolean =
        entry != null && entry.clientGe360Id.isNotBlank() && entry.title.startsWith(PROMISE_PREFIX)

    data class ToLog(val meeting: ClientCheckIn.Meeting, val name: String)

    /** Appuntamenti finiti con un cliente e non ancora segnati. */
    fun toLog(context: Context): List<ToLog> {
        val now = System.currentTimeMillis()
        val meetings = AgendaStore(context).list().filter { it.kind == AgendaEntry.EVENT && it.clientGe360Id.isNotBlank() && it.dueAt in 1..now }
            .map { ClientCheckIn.Meeting(it.id, it.clientGe360Id, it.title, it.dueAt, it.dueAt + maxOf(it.durationMinutes, 0) * 60_000L) }
        val skipped = skips(context).getStringSet(SKIPPED, emptySet()).orEmpty()
        // Prima il filtro sulle date, cosi' si leggono solo i clienti che servono.
        val recent = ClientCheckIn.toLog(meetings, emptyMap(), skipped, now)
        if (recent.isEmpty()) return emptyList()
        return ClientStore(context).use { clients ->
            val reactions = clients.reactions()
            recent.mapNotNull { meeting ->
                val client = clients.getByGe360Id(meeting.clientId) ?: return@mapNotNull null
                val last = (clients.factualTimeline(meeting.clientId, 50).filter { it.kind in CONTACT_KINDS }.map { it.occurredAt } +
                    reactions[client.id].orEmpty().map { it.first }).maxOrNull() ?: 0L
                ToLog(meeting, client.fullName()).takeIf { ClientCheckIn.toLog(listOf(meeting), mapOf(meeting.clientId to last), skipped, now).isNotEmpty() }
            }
        }
    }

    /** «Non serve»: resta solo l'elenco degli ultimi, sono identificativi di agenda. */
    fun skip(context: Context, meetingId: String) {
        val prefs = skips(context)
        prefs.edit().putStringSet(SKIPPED, (prefs.getStringSet(SKIPPED, emptySet()).orEmpty().toList().takeLast(50) + meetingId).toSet()).apply()
    }

    private fun skips(context: Context) = context.getSharedPreferences("ge360_client_to_log", Context.MODE_PRIVATE)
    private const val SKIPPED = "skipped"

    data class Alert(val clientId: String, val jobId: String, val name: String, val risk: ClientOutlook.Risk)
    /** [others] clienti oltre a quelli mostrati; [complete] falso se qualche cantiere non si legge. */
    data class Alerts(val rows: List<Alert>, val others: Int, val complete: Boolean)

    /**
     * I clienti da seguire per la schermata Oggi: uno per riga, prima i gravi. Le promesse
     * scadute mancano apposta: sono gia' nella lista «Da fare oggi» che viene dall'agenda.
     */
    fun alerts(context: Context, limit: Int = 3): Alerts {
        val today = LocalDate.now(DealReader.zone)
        val sites = JobsiteStore(context).use { it.list() }.filter {
            it.clientGe360Id.isNotBlank() && it.status in worked && (it.status in open || date(it.updatedAt).isAfter(today.minusDays(RECENT_DAYS))) }
            .groupBy { it.clientGe360Id }
        val people = ClientStore(context).use { clients ->
            val reactions = clients.reactions()
            clients.search().filter { it.ge360Id in sites || ClientOutlook.contestedAt(reactions[it.id].orEmpty()) != null }.map { client ->
                client to person(client, clients.factualTimeline(client.ge360Id, 200), reactions[client.id].orEmpty(), clients.mind(client)).first
            }
        }
        var complete = true
        val found = people.mapNotNull { (client, person) ->
            val own = sites[client.ge360Id].orEmpty().mapNotNull { site ->
                runCatching { jobs(context, listOf(site)).firstOrNull() }.onFailure { complete = false }.getOrNull() }
            (own.ifEmpty { listOf(null) }).flatMap { job -> ClientOutlook.risks(today, person, job).map { Alert(client.ge360Id, job?.id.orEmpty(), client.fullName(), it) } }
                .filter { it.risk.level != ClientOutlook.Level.GOOD }.minByOrNull { it.risk.level }
        }.sortedBy { it.risk.level }
        return Alerts(found.take(limit), (found.size - limit).coerceAtLeast(0), complete)
    }

    private const val RECENT_DAYS = 90L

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
            milestones.filter { it.status == JobsiteMilestone.STATUS_REQUESTED }.map { ClientOutlook.Payment(it.title, date(it.requestedAt.takeIf { at -> at > 0 } ?: it.updatedAt)) },
            board.total, board.paid, board.margin)
    }

    fun promises(agenda: List<AgendaEntry>): List<ClientOutlook.Promise> =
        agenda.filter { it.kind == AgendaEntry.TASK && it.title.startsWith(PROMISE_PREFIX) && it.dueAt > 0 }.map {
            ClientOutlook.Promise(it.title.substringAfter(": "), date(it.dueAt), if (it.completed) date(it.lastCompletedAt.takeIf { at -> at > 0 } ?: it.updatedAt) else null, it.id)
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
