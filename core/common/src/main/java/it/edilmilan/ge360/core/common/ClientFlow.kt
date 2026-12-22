package it.edilmilan.ge360.core.common

import android.app.Activity
import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Il filo cliente → sopralluogo → preventivo → cantiere (Passo 1).
 *
 * Clienti e Preventivi non vedono Agenda, Cantieri e Preventivi: qui ci sono
 * solo i contratti. L'app collega le implementazioni all'avvio
 * (`ClientFlowWiring`), come gia' fa [it.edilmilan.ge360.core.common.economy.ExpenseInbox].
 * Se un collegamento manca, la lettura restituisce null e la scrittura fallisce
 * con un messaggio chiaro: mai un dato inventato.
 */
object ClientFlow {
    /** Appuntamento di sopralluogo da salvare in Agenda. */
    data class Visit(
        val clientGe360Id: String,
        val clientName: String,
        val address: String,
        val startAt: Long,
        val durationMinutes: Int = 60,
        /** Promemoria la sera prima alle 19:00. */
        val remindEveningBefore: Boolean = true,
        /** Promemoria un'ora prima. */
        val remindHourBefore: Boolean = true,
        val note: String = ""
    )

    /** Promemoria per risentire il cliente (es. dopo l'invio del preventivo). */
    data class FollowUp(val clientGe360Id: String, val title: String, val body: String, val dueAt: Long)

    /** Preventivo appena inviato: da qui nasce la sequenza di ricontatti (Passo 2). */
    data class SentEstimate(
        val clientGe360Id: String,
        val clientName: String,
        val estimateGe360Id: String,
        val estimateNumber: String,
        val estimateTitle: String,
        val sentOn: java.time.LocalDate
    )

    /** Impegno gia' in agenda che si sovrappone a un orario. */
    data class Busy(val title: String, val startAt: Long, val endAt: Long)

    /** Fatti grezzi letti dagli archivi; [ClientJourneyPolicy] li trasforma nel percorso. */
    data class Facts(
        val nextVisitAt: Long?,
        val pastVisitAt: Long?,
        val estimateStatuses: List<String>,
        val openJobsites: Int,
        val closedJobsites: Int
    )

    @Volatile var visitWriter: ((Context, Visit) -> Unit)? = null
    @Volatile var followUpWriter: ((Context, FollowUp) -> Unit)? = null
    @Volatile var busyReader: ((Context, Long, Long) -> List<Busy>)? = null
    @Volatile var factsReader: ((Context, String) -> Facts)? = null
    @Volatile var phoneReader: ((Context, String) -> String)? = null
    /** Mette in agenda 1° e 2° ricontatto e chiusura; restituisce le date. */
    @Volatile var followUpSequenceWriter: ((Context, SentEstimate) -> List<java.time.LocalDate>)? = null

    /** Trattative aperte (preventivi inviati), dalla piu' calda; con un cliente solo le sue. */
    @Volatile var dealsReader: ((Context, String) -> List<DealBoard.Deal>)? = null
    /** Pannello della temperatura; l'ultimo argomento viene chiamato quando qualcosa cambia. */
    @Volatile var dealSheet: ((Activity, DealBoard.Deal, () -> Unit) -> Unit)? = null
    @Volatile var dealOpener: ((Activity, DealBoard.Deal) -> Unit)? = null

    /** Preventivi per esito e registro completo del cliente. */
    @Volatile var storyOpener: ((Activity, String, String) -> Unit)? = null
    /** Segna che cosa ha detto di un preventivo e sposta il ricontatto; restituisce il nuovo giorno. */
    @Volatile var signalWriter: ((Context, DealBoard.Deal, ClientReading.Signal) -> LocalDate)? = null

    fun saveSignal(context: Context, deal: DealBoard.Deal, signal: ClientReading.Signal): LocalDate =
        (signalWriter ?: error("Trattative non disponibili in questa build")).invoke(context.applicationContext, deal, signal)

    /** La scheda unica del cliente: la stessa da Clienti, preventivo e cantiere. False se non si puo' aprire. */
    fun openCard(activity: Activity, clientGe360Id: String, /** Preventivo o cantiere da cui si arriva. */ focusGe360Id: String = ""): Boolean {
        val open = storyOpener ?: return false
        if (clientGe360Id.isBlank()) return false
        open(activity, clientGe360Id, focusGe360Id)
        return true
    }

    /** Null = non leggibile, diverso da "nessuna trattativa". */
    fun deals(context: Context, clientGe360Id: String = ""): List<DealBoard.Deal>? =
        runCatching { dealsReader?.invoke(context.applicationContext, clientGe360Id) }.getOrNull()

    fun saveFollowUpSequence(context: Context, sent: SentEstimate): List<java.time.LocalDate> =
        (followUpSequenceWriter ?: error("Agenda non disponibile in questa build")).invoke(context.applicationContext, sent)

    fun saveVisit(context: Context, visit: Visit) =
        (visitWriter ?: error("Agenda non disponibile in questa build")).invoke(context.applicationContext, visit)

    fun saveFollowUp(context: Context, followUp: FollowUp) =
        (followUpWriter ?: error("Agenda non disponibile in questa build")).invoke(context.applicationContext, followUp)

    /** Null = non verificabile (non "libero"). */
    fun busy(context: Context, startAt: Long, endAt: Long): List<Busy>? =
        runCatching { busyReader?.invoke(context.applicationContext, startAt, endAt) }.getOrNull()

    fun facts(context: Context, clientGe360Id: String): Facts? =
        runCatching { factsReader?.invoke(context.applicationContext, clientGe360Id) }.getOrNull()

    fun phone(context: Context, clientGe360Id: String): String =
        runCatching { phoneReader?.invoke(context.applicationContext, clientGe360Id) }.getOrNull().orEmpty()

    /** Numero per wa.me: solo cifre, con prefisso 39 se manca. Vuoto se non e' un numero. */
    fun whatsappNumber(phone: String): String {
        val digits = phone.filter { it.isDigit() }.removePrefix("00")
        if (digits.length < 6) return ""
        return if (digits.startsWith("39") && digits.length > 10) digits else "39$digits"
    }
}

/** Regole pure del percorso: niente Android, testate in JVM. */
object ClientJourneyPolicy {
    const val CONTACT = 0
    const val VISIT = 1
    const val ESTIMATE = 2
    const val JOBSITE = 3
    const val CLOSED = 4
    val LABELS = listOf("Contatto", "Sopralluogo", "Preventivo", "Cantiere", "Chiuso")

    /**
     * [current] e' il passo da fare adesso: quelli prima sono fatti.
     * [canBookVisit] dice se ha senso mostrare "Fissa sopralluogo".
     */
    data class Journey(val current: Int, val next: String, val canBookVisit: Boolean)

    // Stati dei preventivi come scritti in archivio (EstimateStatuses).
    private const val SENT = "Inviato"
    private const val ACCEPTED = "Accettato"
    private val STARTED = setOf("Lavoro iniziato", "Completato")
    private val CLOSED_ESTIMATE = setOf("Rifiutato", "Scaduto")

    fun journey(facts: ClientFlow.Facts, zone: ZoneId = ZoneId.of("Europe/Rome")): Journey = when {
        facts.openJobsites > 0 -> Journey(JOBSITE, "Cantiere in corso", false)
        facts.closedJobsites > 0 -> Journey(CLOSED, "Lavoro concluso: cliente da tenere vicino", true)
        facts.estimateStatuses.any { it == ACCEPTED || it in STARTED } ->
            Journey(JOBSITE, "Preventivo accettato: programma il cantiere", false)
        facts.estimateStatuses.any { it == SENT } ->
            Journey(ESTIMATE, "Preventivo inviato: in attesa di risposta", false)
        facts.estimateStatuses.isNotEmpty() && facts.estimateStatuses.all { it in CLOSED_ESTIMATE } ->
            Journey(ESTIMATE, "Preventivo non accettato: valuta un nuovo contatto", true)
        facts.estimateStatuses.isNotEmpty() -> Journey(ESTIMATE, "Preventivo da completare e inviare", false)
        facts.nextVisitAt != null -> Journey(VISIT, "Sopralluogo fissato: " + whenLabel(facts.nextVisitAt, zone), false)
        facts.pastVisitAt != null -> Journey(ESTIMATE, "Sopralluogo fatto: prepara il preventivo", true)
        else -> Journey(VISIT, "Prossimo passo: fissa il sopralluogo", true)
    }

    /** "mer 23 dic alle 14:30" */
    fun whenLabel(at: Long, zone: ZoneId = ZoneId.of("Europe/Rome")): String {
        val time = Instant.ofEpochMilli(at).atZone(zone)
        return time.format(DateTimeFormatter.ofPattern("EEE d MMM 'alle' HH:mm", Locale.ITALIAN))
    }

    /** Messaggio WhatsApp di conferma del sopralluogo. */
    fun visitMessage(firstName: String, at: Long, address: String, zone: ZoneId = ZoneId.of("Europe/Rome")): String {
        val greeting = if (firstName.isBlank()) "Buongiorno" else "Buongiorno $firstName"
        val where = if (address.isBlank()) "" else " in $address"
        return "$greeting, le confermo il sopralluogo per " + whenLabel(at, zone) + where +
            ". Per qualsiasi cosa mi scriva pure qui.\nMilan – Edil Milan Stevic"
    }

    /**
     * Giorno in cui risentire il cliente dopo l'invio del preventivo: 4 giorni dopo,
     * spostato al lunedi' se cade nel fine settimana.
     */
    fun followUpDay(sent: LocalDate): LocalDate {
        val day = sent.plusDays(4)
        return when (day.dayOfWeek) {
            java.time.DayOfWeek.SATURDAY -> day.plusDays(2)
            java.time.DayOfWeek.SUNDAY -> day.plusDays(1)
            else -> day
        }
    }
}
