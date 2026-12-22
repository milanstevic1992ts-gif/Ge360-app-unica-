package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaReminderScheduler
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.clienti.ClientBackupManager
import it.edilmilan.ge360.clienti.ClientFactualEventV1
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.ClientReading
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.FollowUpStrategy
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.EstimateRelationTypes
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Unico punto che legge una trattativa dagli archivi: la strategia, il pallino in
 * Preventivi, la scheda cliente e Oggi dicono cosi' sempre la stessa cosa.
 * Da chiamare fuori dal thread della schermata.
 */
internal object DealReader {
    val zone: ZoneId = ZoneId.of("Europe/Rome")

    data class Snapshot(val client: ClientRecord, val estimate: EstimateRecord,
                        val facts: FollowUpStrategy.Facts, val tasks: List<AgendaEntry>)

    /** Numero del preventivo scritto nel promemoria di ricontatto ("Preventivo N · titolo"). */
    fun numberOf(task: AgendaEntry): String = task.body.substringBefore(" · ").trim().removePrefix("Preventivo ").trim()

    private fun isFollowUp(entry: AgendaEntry) = entry.title.startsWith(ClientFlowWiring.FOLLOW_UP_PREFIX)

    /** [estimateId] se noto, altrimenti l'ultimo preventivo inviato al cliente. */
    fun read(context: Context, estimateId: String, clientId: String): Snapshot {
        val estimate = EstimateStore(context).use { store ->
            if (estimateId.isNotBlank()) store.getByGe360Id(estimateId)?.takeIf { it.status == EstimateStatuses.SENT }
            else store.list(status = EstimateStatuses.SENT).filter { it.clientGe360Id == clientId }.maxByOrNull { it.updatedAt }
        } ?: error("Nessun preventivo inviato e in attesa per questo cliente")
        return ClientStore(context).use { clients ->
            val client = clients.getByGe360Id(estimate.clientGe360Id) ?: error("Collega un cliente a questo preventivo per leggere la trattativa")
            snapshot(client, estimate, clients, AgendaStore(context).list(), cheaper(context, estimate))
        }
    }

    /** Tutte le trattative aperte, gia' ordinate. Con [clientId] solo quelle del cliente. */
    fun deals(context: Context, clientId: String = "", today: LocalDate = LocalDate.now(zone)): List<DealBoard.Deal> {
        val estimates = EstimateStore(context).use { store ->
            store.dashboardRows().filter { it.status == EstimateStatuses.SENT }.mapNotNull { store.getByGe360Id(it.ge360Id) }
        }.filter { clientId.isBlank() || it.clientGe360Id == clientId }
        if (estimates.isEmpty()) return emptyList()
        val agenda = AgendaStore(context).list()
        return DealBoard.order(ClientStore(context).use { clients ->
            estimates.map { estimate ->
                val client = clients.getByGe360Id(estimate.clientGe360Id)
                val work = estimate.title.ifBlank { estimate.workType }
                if (client == null) return@map DealBoard.Deal(estimate.ge360Id, "", estimate.number, estimate.clientName, work,
                    estimate.finalTotal, ClientReading.Heat.UNKNOWN, "", ClientProfile.Channel.UNKNOWN, null)
                val snap = snapshot(client, estimate, clients, agenda, null)
                val plan = FollowUpStrategy.plan(snap.facts, today)
                DealBoard.Deal(estimate.ge360Id, client.ge360Id, estimate.number,
                    client.fullName().ifBlank { estimate.clientName }, work, estimate.finalTotal, plan.reading.heat,
                    plan.reading.last?.signal?.label ?: plan.reading.reasons.firstOrNull().orEmpty(), plan.channel,
                    DealBoard.nextOn(openTask(snap)?.let { date(it.dueAt) }, snap.tasks.isNotEmpty(), plan.dueOn))
            }
        })
    }

    fun openTask(snap: Snapshot): AgendaEntry? = snap.tasks.filter { !it.completed && it.dueAt > 0 }.minByOrNull { it.dueAt }

    private fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    private fun snapshot(client: ClientRecord, estimate: EstimateRecord, clients: ClientStore, agenda: List<AgendaEntry>,
                         cheaper: Pair<String, Double>?): Snapshot {
        val tasks = agenda.filter { it.clientGe360Id == client.ge360Id && isFollowUp(it) && numberOf(it) == estimate.number.trim() }
            .sortedBy { it.dueAt }
        // Inviato il: quando sono nati i suoi ricontatti; altrimenti l'ultima modifica.
        val sentAt = tasks.minOfOrNull { it.createdAt } ?: estimate.updatedAt
        return Snapshot(client, estimate, FollowUpStrategy.Facts(
            firstName = client.firstName.trim(), fullName = client.fullName(),
            estimateTitle = estimate.title, estimateNumber = estimate.number, total = estimate.finalTotal,
            sentOn = date(sentAt), 
            // Le risposte che mancano nel profilo vengono da quello che ha gia' fatto piu' volte.
            profile = ClientMind.complete(ClientProfile.decode(client.profile), clients.mind(client)), cheaperVariant = cheaper,
            seen = seen(clients, client.ge360Id, estimate.number),
            validUntil = date(estimate.createdAt).plusDays(estimate.validityDays.toLong())
        ), tasks)
    }

    /** I segnali segnati per un preventivo, dal piu' vecchio. */
    fun seen(clients: ClientStore, clientId: String, number: String): List<ClientReading.Seen> =
        clients.factualTimeline(clientId, 200).mapNotNull { event ->
            ClientReading.decode(event.description, number)?.let { ClientReading.Seen(it, date(event.occurredAt)) }
        }.reversed()

    private fun cheaper(context: Context, estimate: EstimateRecord): Pair<String, Double>? = runCatching {
        EstimateLifecycleStore(context).use { lifecycle ->
            val variants = lifecycle.children(lifecycle.rootEstimate(estimate.ge360Id)).filter { it.type == EstimateRelationTypes.VARIANT }
            EstimateStore(context).use { store -> variants.mapNotNull { store.getByGe360Id(it.childGe360Id) } }
                .filter { it.finalTotal > 0 && it.finalTotal < estimate.finalTotal }
                .maxByOrNull { it.finalTotal } // la piu' vicina, non la piu' spoglia
                ?.let { it.title.ifBlank { it.number } to (estimate.finalTotal - it.finalTotal) }
        }
    }.getOrNull()

    /** Scrive il segnale nella storia del cliente e sposta il ricontatto al giorno giusto. */
    fun record(context: Context, snap: Snapshot, signal: ClientReading.Signal, note: String, next: LocalDate) {
        ClientStore(context).use { store ->
            store.addFactualEvent(ClientFactualEventV1(UUID.randomUUID().toString(), snap.client.ge360Id, null, "Follow-up",
                ClientReading.encode(signal, snap.estimate.number, note.take(1500)), "Manuale", occurredAt = System.currentTimeMillis()))
        }
        ClientBackupManager.performSoon(context)
        reschedule(context, snap, next)
    }

    /** Il ricontatto aperto va a [next]; quelli dopo restano almeno una settimana piu' in la'. */
    private fun reschedule(context: Context, snap: Snapshot, next: LocalDate) {
        val agenda = AgendaStore(context)
        val now = System.currentTimeMillis()
        // Un promemoria per oggi alle 9 gia' passate non suonerebbe: si mette tra un'ora.
        fun at(day: LocalDate) = maxOf(day.atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), now + 3_600_000L)
        val body = listOf("Preventivo " + snap.estimate.number, snap.estimate.title).filter { it.isNotBlank() }.joinToString(" · ")
        val open = agenda.list().filter { it.clientGe360Id == snap.client.ge360Id && !it.completed && isFollowUp(it) &&
            numberOf(it) == snap.estimate.number.trim() }.sortedBy { it.dueAt }
        if (open.isEmpty()) agenda.save(AgendaEntry(kind = AgendaEntry.TASK,
            title = ClientFlowWiring.FOLLOW_UP_PREFIX + snap.client.fullName() + " · prossima mossa", body = body, dueAt = at(next),
            reminderEnabled = true, priority = AgendaEntry.HIGH, scope = AgendaEntry.WORK, clientGe360Id = snap.client.ge360Id))
        var floor = next
        open.forEachIndexed { index, task ->
            val planned = date(task.dueAt)
            val day = if (index == 0) next else FollowUpStrategy.weekday(maxOf(planned, floor.plusDays(7)))
            floor = day
            if (index == 0 || day != planned) agenda.save(task.copy(dueAt = at(day), alertedDueAt = 0L, updatedAt = now))
        }
        AgendaReminderScheduler.reschedule(context)
    }
}
