package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaReminderScheduler
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.preventivi.EstimateStore
import java.time.Instant
import java.time.ZoneId

/**
 * Collega [ClientFlow] agli archivi veri. Solo qui l'app conosce insieme
 * Agenda, Clienti, Preventivi e Cantieri; i moduli restano indipendenti.
 */
internal object ClientFlowWiring {
    private val zone: ZoneId = ZoneId.of("Europe/Rome")

    fun install() {
        ClientFlow.visitWriter = ::saveVisit
        ClientFlow.followUpWriter = ::saveFollowUp
        ClientFlow.busyReader = ::busy
        ClientFlow.factsReader = ::facts
        ClientFlow.phoneReader = { context, id -> ClientStore(context).use { it.getByGe360Id(id)?.phone.orEmpty() } }
    }

    /**
     * Un appuntamento (con promemoria un'ora prima) e, se richiesto, un
     * promemoria a parte la sera prima alle 19:00: l'Agenda ha un solo anticipo
     * per voce, quindi sono due voci collegate allo stesso cliente.
     */
    private fun saveVisit(context: Context, visit: ClientFlow.Visit) {
        require(visit.clientGe360Id.isNotBlank()) { "Salva prima il cliente" }
        require(visit.startAt > System.currentTimeMillis()) { "Scegli un orario futuro" }
        val store = AgendaStore(context)
        val title = "Sopralluogo · " + visit.clientName.ifBlank { "cliente" }
        store.save(AgendaEntry(
            kind = AgendaEntry.EVENT, title = title,
            body = listOf(visit.address, visit.note).filter { it.isNotBlank() }.joinToString("\n"),
            dueAt = visit.startAt, durationMinutes = visit.durationMinutes.coerceIn(15, 480),
            reminderEnabled = visit.remindHourBefore, reminderLeadMinutes = if (visit.remindHourBefore) 60 else 0,
            priority = AgendaEntry.HIGH, scope = AgendaEntry.WORK, clientGe360Id = visit.clientGe360Id
        ))
        if (visit.remindEveningBefore) {
            val start = Instant.ofEpochMilli(visit.startAt).atZone(zone)
            val evening = start.toLocalDate().minusDays(1).atTime(19, 0).atZone(zone).toInstant().toEpochMilli()
            if (evening > System.currentTimeMillis()) store.save(AgendaEntry(
                kind = AgendaEntry.TASK,
                title = "Domani alle %02d:%02d: sopralluogo %s".format(start.hour, start.minute, visit.clientName),
                body = visit.address, dueAt = evening, reminderEnabled = true, reminderLeadMinutes = 0,
                scope = AgendaEntry.WORK, clientGe360Id = visit.clientGe360Id
            ))
        }
        AgendaReminderScheduler.reschedule(context)
    }

    private fun saveFollowUp(context: Context, followUp: ClientFlow.FollowUp) {
        AgendaStore(context).save(AgendaEntry(
            kind = AgendaEntry.TASK, title = followUp.title, body = followUp.body, dueAt = followUp.dueAt,
            reminderEnabled = true, reminderLeadMinutes = 0, priority = AgendaEntry.HIGH,
            scope = AgendaEntry.WORK, clientGe360Id = followUp.clientGe360Id
        ))
        AgendaReminderScheduler.reschedule(context)
    }

    /** Appuntamenti non completati che si sovrappongono a [startAt, endAt). */
    private fun busy(context: Context, startAt: Long, endAt: Long): List<ClientFlow.Busy> =
        AgendaStore(context).list().filter { it.kind == AgendaEntry.EVENT && !it.completed && it.dueAt > 0 }
            .map { ClientFlow.Busy(it.title, it.dueAt, it.dueAt + maxOf(it.durationMinutes, 60) * 60_000L) }
            .filter { it.startAt < endAt && it.endAt > startAt }

    private fun facts(context: Context, clientId: String): ClientFlow.Facts {
        val now = System.currentTimeMillis()
        val visits = AgendaStore(context).list().filter { it.clientGe360Id == clientId && it.kind == AgendaEntry.EVENT && it.dueAt > 0 }
        val estimates = EstimateStore(context).use { store -> store.list().filter { it.clientGe360Id == clientId }.map { it.status } }
        val jobsites = JobsiteStore(context).use { store -> store.list().filter { it.clientGe360Id == clientId } }
        // A jobsite still at "Sopralluogo" or "Preventivo" is not a job in progress yet.
        val open = setOf(JobsiteStore.STATUS_SCHEDULED, JobsiteStore.STATUS_ACTIVE, JobsiteStore.STATUS_PAUSED)
        val closed = setOf(JobsiteStore.STATUS_COMPLETED, JobsiteStore.STATUS_ARCHIVED)
        return ClientFlow.Facts(
            nextVisitAt = visits.filter { it.dueAt >= now && !it.completed }.minOfOrNull { it.dueAt },
            pastVisitAt = visits.filter { it.dueAt < now }.maxOfOrNull { it.dueAt },
            estimateStatuses = estimates,
            openJobsites = jobsites.count { it.status in open },
            closedJobsites = jobsites.count { it.status in closed }
        )
    }
}
