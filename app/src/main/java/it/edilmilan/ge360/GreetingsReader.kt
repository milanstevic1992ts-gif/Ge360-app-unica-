package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.GreetingSendRecord
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientOutlook
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.GreetingAudience
import it.edilmilan.ge360.core.common.GreetingCalendar
import it.edilmilan.ge360.core.common.GreetingCandidate
import it.edilmilan.ge360.core.common.GreetingKind
import it.edilmilan.ge360.core.common.GreetingMessage
import it.edilmilan.ge360.core.common.GreetingOccasion
import it.edilmilan.ge360.core.common.GreetingSettings
import it.edilmilan.ge360.core.common.GreetingSettingsStore
import it.edilmilan.ge360.messaggi.TemplateStore
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Passo 6 — legge clienti, preventivi, cantieri e modelli e li passa alle
 * regole pure ([GreetingAudience], [GreetingMessage]). Solo letture: gli invii
 * si registrano da [GreetingsTodayActivity] dopo la conferma di Milan.
 */
internal object GreetingsReader {
    private val zone = GreetingCalendar.ROME
    private val ACCEPTED = setOf(EstimateStatuses.ACCEPTED, EstimateStatuses.IN_PROGRESS, EstimateStatuses.COMPLETED)
    private val RECEIVED = ACCEPTED + setOf(EstimateStatuses.SENT, EstimateStatuses.REJECTED, EstimateStatuses.EXPIRED)
    private val CLOSED = setOf(JobsiteStore.STATUS_COMPLETED, JobsiteStore.STATUS_ARCHIVED)
    private const val ACQUIRED_PHASE = "Cliente acquisito"

    /** Un cliente con tutto quello che serve a lista e messaggio. */
    data class Person(
        val client: ClientRecord,
        val candidate: GreetingCandidate,
        /** Cantiere da citare in {lavoro}: l'ultimo chiuso, altrimenti l'ultimo aperto. */
        val job: JobsiteRecord?,
        val autoTone: GreetingMessage.Tone,
        val toneReason: String
    )

    /** Una riga della lista di oggi. */
    data class Row(val person: Person, val occasion: GreetingOccasion) {
        val key: String get() = person.client.ge360Id + "|" + occasion.key + "|" + occasion.year
    }

    data class Day(
        val date: LocalDate,
        val settings: GreetingSettings,
        val rows: List<Row>,
        /** Registrati oggi (inviati o saltati), con il nome del cliente. */
        val doneToday: List<Pair<String, GreetingSendRecord>>,
        val templates: Map<String, String>,
        val weekPreview: String
    ) {
        val sentToday: Int get() = doneToday.count { it.second.status == GreetingSendRecord.STATUS_SENT }
        val total: Int get() = sentToday + rows.size
        val labels: List<String> get() = rows.map { it.occasion.label }.distinct()
    }

    /** Clienti con i fatti che servono. [withClosures] legge la data di chiusura (solo per gli anniversari). */
    fun people(context: Context, settings: GreetingSettings): List<Person> {
        val app = context.applicationContext
        val clients = ClientStore(app).use { store ->
            val reactions = store.reactions()
            store.search().map { client ->
                // L'ultima impressione vera: gli auguri stessi non contano. L'umore e' quello della scheda cliente.
                client to ClientOutlook.greetingSignal(reactions[client.id].orEmpty(),
                    store.interactions(client.id, 20).firstOrNull { !it.reason.startsWith("Auguri") }?.signal)
            }
        }
        val estimates = runCatching { EstimateStore(app).use { it.list() } }.getOrDefault(emptyList())
            .groupBy { it.clientGe360Id }
        val jobs = runCatching { JobsiteStore(app).use { it.list() } }.getOrDefault(emptyList())
            .groupBy { it.clientGe360Id }
        val closures = if (!settings.anniversaries) emptyMap() else runCatching {
            JobsiteWorkflowStore(app).use { store ->
                jobs.values.flatten().filter { it.status in CLOSED && it.ge360Id.isNotBlank() }.associate { job ->
                    job.ge360Id to store.eventsInRange(job.ge360Id, 0, Long.MAX_VALUE)
                        .lastOrNull { it.eventType == "JOBSITE_ARCHIVED" }
                        ?.let { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }
                }
            }
        }.getOrDefault(emptyMap())
        return clients.map { (client, lastSignal) ->
            val own = jobs[client.ge360Id].orEmpty()
            val closed = own.filter { it.status in CLOSED }
            val statuses = estimates[client.ge360Id].orEmpty().map { it.status }
            val acquired = client.relationshipPhase == ACQUIRED_PHASE || closed.isNotEmpty() || statuses.any { it in ACCEPTED }
            val job = closed.maxByOrNull { it.updatedAt } ?: own.filter { it.status !in CLOSED }.maxByOrNull { it.updatedAt }
            val profile = ClientProfile.decode(client.profile)
            val tone = GreetingMessage.autoTone(client.temperature, profile, acquired)
            val reason = when {
                client.temperature == "Freddo" || client.temperature == "Dormiente" -> "cliente ${client.temperature.lowercase()}"
                !acquired -> "non ancora cliente"
                profile.decider == ClientProfile.Decider.ADMIN -> "decide l'amministratore"
                client.temperature == "Caldo" -> "cliente caldo"
                else -> "temperatura «${client.temperature}»"
            }
            Person(
                client = client,
                candidate = GreetingCandidate(
                    clientGe360Id = client.ge360Id,
                    firstName = client.firstName.trim(),
                    fullName = listOf(client.firstName.trim(), client.lastName.trim()).filter { it.isNotEmpty() }.joinToString(" "),
                    whatsapp = ClientFlow.whatsappNumber(client.phone),
                    greetingsEnabled = client.greetingsEnabled,
                    temperature = client.temperature,
                    lastSignal = lastSignal,
                    acquired = acquired,
                    receivedEstimate = statuses.any { it in RECEIVED },
                    birthday = client.birthday,
                    closedOn = closed.mapNotNull { closures[it.ge360Id] }.maxOrNull()
                ),
                job = job, autoTone = tone, toneReason = reason
            )
        }
    }

    fun day(context: Context, date: LocalDate = LocalDate.now(zone)): Day {
        val app = context.applicationContext
        val settings = GreetingSettingsStore.load(app)
        val carried = GreetingSettingsStore.carried(app)
        val people = people(app, settings)
        val byId = people.associateBy { it.client.ge360Id }
        // Natale e Capodanno rimandati possono appartenere all'anno prima (Capodanno → 1° gennaio).
        val (done, sends) = ClientStore(app).use { it.greetingDoneKeys(setOf(date.year - 1, date.year)) to it.greetingSends(years = setOf(date.year - 1, date.year)) }
        val rows = GreetingAudience.due(people.map { it.candidate }, date, settings, done, carried)
            .mapNotNull { due -> byId[due.candidate.clientGe360Id]?.let { Row(it, due.occasion) } }
            .sortedWith(compareBy<Row> { it.occasion.label }.thenBy { it.person.client.lastName.lowercase() }.thenBy { it.person.client.firstName.lowercase() })
        val doneToday = sends.filter { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() == date }
            .map { (byId[it.clientGe360Id]?.client?.fullName() ?: "Cliente") to it }
        val monday = GreetingCalendar.mondayOf(date)
        val week = if (date != monday) "" else weekPreview(people, monday, settings, app)
        return Day(date, settings, rows, doneToday, templates(app), week)
    }

    private fun weekPreview(people: List<Person>, monday: LocalDate, settings: GreetingSettings, app: Context): String {
        val done = ClientStore(app).use { it.greetingDoneKeys(setOf(monday.year, monday.plusDays(6).year)) }
        val candidates = people.map { it.candidate }
        return GreetingAudience.weekPreview((0L..6L).map { GreetingAudience.due(candidates, monday.plusDays(it), settings, done) })
    }

    /** Per "Oggi": quanti auguri restano oggi, per quali ricorrenze, e l'anteprima del lunedi'. */
    data class Summary(val pending: Int, val labels: List<String>, val weekPreview: String)

    fun summary(context: Context, date: LocalDate = LocalDate.now(zone)): Summary =
        day(context, date).let { Summary(it.rows.size, it.labels, it.weekPreview) }

    /** Modelli "Auguri" di Milan per titolo; quelli cancellati tornano al testo fisso. */
    private fun templates(app: Context): Map<String, String> = runCatching {
        TemplateStore(app).use { store ->
            store.search(mode = GreetingMessage.CATEGORY).associate { it.title to it.body }
        }
    }.getOrDefault(emptyMap())

    fun template(day: Day, kind: GreetingKind, tone: GreetingMessage.Tone): String =
        day.templates[GreetingMessage.templateTitle(kind, tone)]?.takeIf { it.isNotBlank() } ?: GreetingMessage.defaultTemplate(kind, tone)

    fun facts(person: Person, occasion: GreetingOccasion, settings: GreetingSettings, today: LocalDate): GreetingMessage.Facts {
        val since = Instant.ofEpochMilli(person.client.createdAt).atZone(zone).toLocalDate()
        return GreetingMessage.Facts(
            firstName = person.candidate.firstName,
            fullName = person.candidate.fullName,
            jobTitle = person.job?.title,
            jobAddress = person.job?.address,
            years = ChronoUnit.YEARS.between(since, today).toInt().coerceAtLeast(0),
            occasionLabel = occasion.label,
            signature = settings.signature
        )
    }

    /** Il messaggio pronto per una riga, o null se il modello resta vuoto. */
    fun message(day: Day, row: Row, tone: GreetingMessage.Tone): String? =
        GreetingMessage.build(template(day, row.occasion.kind, tone), facts(row.person, row.occasion, day.settings, day.date))

    /** "il bagno in via Rossetti 12" o il titolo del cantiere; vuoto se nessun cantiere. */
    fun jobLabel(person: Person): String {
        val job = person.job ?: return ""
        return GreetingMessage.jobPhrase(job.title, job.address)?.replaceFirstChar { it.uppercase() } ?: job.title
    }
}
