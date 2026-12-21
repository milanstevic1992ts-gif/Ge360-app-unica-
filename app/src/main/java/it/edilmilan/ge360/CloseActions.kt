package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.agenda.*
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.preventivi.EstimateStore

internal object CloseActions {
    private const val ACQUIRED = "Cliente acquisito"

    @Synchronized fun change(ctx: Context, previous: ClosingData, reason: String, reopen: Boolean) {
        val data = ClosingData(ctx, previous.id)
        check(data.archived == reopen && data.checks == previous.checks &&
            data.live.client?.ge360Id == previous.live.client?.ge360Id) { "Dati cambiati, riapri la scheda" }
        val id = data.id
        val client = data.live.client
        val phase = client?.relationshipPhase.orEmpty()
        if (!reopen) {
            require(data.checks.all { it.ok } || reason.isNotBlank()) { "Indica il motivo" }
            if (reason.isNotBlank()) JobsiteArchiveStore(ctx).use { store ->
                store.saveMemo(JobsiteMemo(jobsiteId = id, type = JobsiteMemoTypes.INTERNAL,
                    text = "Motivo chiusura · $reason"))
            }
        }
        JobsiteWorkflowStore(ctx).use { store ->
            if (reopen) store.recordEvent(id, "JOBSITE_REOPENED", "Cantiere riaperto")
            else store.recordEvent(id, "JOBSITE_ARCHIVED", "Fine cantiere",
                listOfNotNull(client?.temperature, data.live.last?.reason, data.live.last?.detail)
                    .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Non disponibile" },
                "phase:${client?.ge360Id}:$phase")
        }
        JobsiteStore(ctx).use { jobs ->
            jobs.setStatus(data.site.id, if (reopen) JobsiteStore.STATUS_ACTIVE else JobsiteStore.STATUS_ARCHIVED)
        }
        if (client == null) return
        val prefix = "phase:${client.ge360Id}:"
        val old = data.closure?.entityId?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)
        val restore = reopen && phase == ACQUIRED && !old.isNullOrBlank() &&
            JobsiteStore(ctx).use { jobs -> jobs.forClient(client.id).none { it.status == JobsiteStore.STATUS_ARCHIVED } }
        if (!reopen || restore) ClientStore(ctx).use { clients ->
            clients.getByGe360Id(client.ge360Id)?.takeIf { it.relationshipPhase == phase }?.let {
                it.relationshipPhase = if (restore) requireNotNull(old) else ACQUIRED
                clients.save(it)
            }
        }
        if (reopen) return
        val all = EstimateStore(ctx).use { it.list() }.filter { it.clientGe360Id == client.ge360Id }
        val numbers = data.estimates.map { it.number }.filter { number ->
            number.isNotBlank() && all.none { it.number == number && it.jobsiteId != id }
        }
        val agenda = AgendaStore(ctx)
        agenda.list().filter { entry ->
            !entry.completed && entry.clientGe360Id == client.ge360Id &&
                entry.title.startsWith(ClientFlowWiring.FOLLOW_UP_PREFIX) &&
                (entry.jobsiteGe360Id == id || entry.jobsiteGe360Id.isBlank() &&
                    numbers.any { entry.body.substringBefore(" · ") == "Preventivo $it" })
        }.forEach { agenda.setCompleted(it.id, true) }
        AgendaReminderScheduler.reschedule(ctx)
    }

    fun remind(ctx: Context, data: ClosingData) {
        val day = requireNotNull(data.report.end).plusMonths(12)
        val agenda = AgendaStore(ctx)
        val key = "controllo-${data.id}-$day"
        if (agenda.list().none { it.id == key }) agenda.save(AgendaEntry(id = key, kind = AgendaEntry.TASK,
            title = "Controllo · ${data.site.displayTitle()}", scope = AgendaEntry.WORK,
            dueAt = day.atTime(9,0).atZone(LiveJobsite.zone).toInstant().toEpochMilli(),
            reminderEnabled = true, clientGe360Id = data.live.client?.ge360Id.orEmpty(), jobsiteGe360Id = data.id))
        AgendaReminderScheduler.reschedule(ctx)
    }
}
