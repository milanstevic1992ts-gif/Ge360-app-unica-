package it.edilmilan.ge360.core.common

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * I preventivi inviati visti come trattative: quanto sono calde, qual e' la
 * prossima mossa e in che ordine guardarle. Regole pure, con test ([DealBoardTest]).
 */
object DealBoard {
    data class Deal(
        val estimateGe360Id: String,
        /** Vuoto se il preventivo non e' collegato a un cliente: non c'e' storia da leggere. */
        val clientGe360Id: String,
        val number: String,
        val clientName: String,
        val work: String,
        val total: Double,
        val heat: ClientReading.Heat,
        /** Che cosa e' successo per ultimo, vuoto se non e' stato segnato niente. */
        val signal: String,
        val channel: ClientProfile.Channel,
        /** Giorno della prossima mossa; null = tutti i ricontatti fatti, si aspetta la risposta. */
        val dueOn: LocalDate?
    ) {
        val linked: Boolean get() = clientGe360Id.isNotBlank()
        fun title(): String = listOf(clientName.trim().ifEmpty { "Cliente non indicato" }, work.trim())
            .filter { it.isNotEmpty() }.joinToString(" · ")
        fun dueToday(today: LocalDate): Boolean = linked && dueOn != null && !dueOn.isAfter(today)
    }

    /** Prima dove si puo' chiudere. "Da capire" sta prima di "Fredda": li' basta una telefonata per saperlo. */
    fun rank(heat: ClientReading.Heat?): Int = when (heat) {
        ClientReading.Heat.HOT -> 0
        ClientReading.Heat.WARM -> 1
        ClientReading.Heat.UNKNOWN -> 2
        ClientReading.Heat.COLD -> 3
        null -> 4
    }

    /** Dalla piu' calda alla piu' fredda; a pari temperatura chi va sentito prima, poi l'importo maggiore. */
    fun order(deals: List<Deal>): List<Deal> = deals.sortedWith(
        compareBy<Deal> { rank(it.heat) }.thenBy { it.dueOn ?: LocalDate.MAX }.thenByDescending { it.total })

    /**
     * Giorno della prossima mossa. Comanda l'agenda, perche' e' li' che Milan sposta;
     * se i ricontatti ci sono stati e sono tutti fatti si aspetta, senza insistere.
     */
    fun nextOn(openTaskOn: LocalDate?, hadTasks: Boolean, planned: LocalDate): LocalDate? =
        openTaskOn ?: if (hadTasks) null else planned

    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

    /** "Chiama oggi", "Scrivi domani", "Aspetta la risposta". */
    fun move(deal: Deal, today: LocalDate): String {
        if (!deal.linked) return "Collega il cliente"
        val due = deal.dueOn ?: return "Aspetta la risposta"
        val verb = when (deal.channel) {
            ClientProfile.Channel.PHONE -> "Chiama"
            ClientProfile.Channel.IN_PERSON -> "Proponi di vedervi"
            else -> "Scrivi"
        }
        return verb + " " + when {
            !due.isAfter(today) -> "oggi"
            due == today.plusDays(1) -> "domani"
            else -> due.format(day)
        }
    }

    /** La temperatura e' sempre anche una parola: il colore da solo non basta. */
    fun detail(deal: Deal, today: LocalDate): String =
        listOf(deal.heat.label, deal.signal, move(deal, today)).filter { it.isNotBlank() }.joinToString(" · ")

    /**
     * Riordina solo i ricontatti, dal piu' caldo, lasciando ferme le altre voci
     * della giornata. [heatOf] restituisce null per cio' che non e' un ricontatto.
     */
    fun <T> hottestFirst(items: List<T>, heatOf: (T) -> ClientReading.Heat?): List<T> {
        val sorted = items.filter { heatOf(it) != null }.sortedBy { rank(heatOf(it)) }.iterator()
        return items.map { if (heatOf(it) != null) sorted.next() else it }
    }

    /**
     * Da portare in cantiere quando accetta: i dubbi della trattativa diventano
     * attenzioni sul lavoro. Parole neutre: la nota resta nella scheda cantiere.
     */
    fun jobsiteCare(signals: Collection<ClientReading.Signal>): String = signals.distinct().mapNotNull {
        when (it) {
            ClientReading.Signal.WORRIED -> "protezioni curate e avvisi puntuali sui tempi"
            ClientReading.Signal.TOO_EXPENSIVE -> "concordare ogni extra prima di farlo"
            ClientReading.Signal.TALKS_AT_HOME -> "far confermare le scelte a tutti in casa"
            ClientReading.Signal.WAITS_MONEY -> "verificare i pagamenti prima di ogni fase"
            ClientReading.Signal.ASKS_START -> "la data di inizio è importante"
            else -> null
        }
    }.joinToString("; ").let { if (it.isEmpty()) "" else "Attenzioni: $it" }
}
