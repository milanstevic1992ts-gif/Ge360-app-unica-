package it.edilmilan.ge360.core.common

import java.time.LocalDate

/**
 * La storia di un cliente: com'e' finito ogni preventivo e, giorno per giorno,
 * che cosa e' successo. Regole pure, con test ([ClientStoryTest]): niente si
 * salva qui, si rilegge da quello che e' gia' negli archivi.
 */
object ClientStory {
    /** Com'e' finito un preventivo. "Mai accettati" = scaduti senza una risposta. */
    enum class Outcome(val label: String) {
        WAITING("In attesa"), WON("Accettati"), REJECTED("Rifiutati"), EXPIRED("Mai accettati"), DRAFT("Mai inviati")
    }

    // Stati come scritti in archivio (EstimateStatuses).
    fun outcome(status: String): Outcome = when (status) {
        "Inviato" -> Outcome.WAITING
        "Accettato", "Lavoro iniziato", "Completato" -> Outcome.WON
        "Rifiutato" -> Outcome.REJECTED
        "Scaduto" -> Outcome.EXPIRED
        else -> Outcome.DRAFT
    }

    data class Step(val at: Long, val status: String)

    data class Quote(val estimateGe360Id: String, val number: String, val work: String, val status: String, val total: Double,
                     /** Quando e' arrivato all'esito attuale. */
                     val since: Long, val reason: String) {
        val outcome: Outcome get() = outcome(status)
    }

    enum class Kind(val label: String) { TEMPERATURE("Temperature"), QUOTE("Preventivi"), CONTACT("Contatti") }

    /** [heat] solo per le righe di temperatura della trattativa. */
    data class Entry(val at: Long, val kind: Kind, val title: String, val detail: String,
                     val heat: ClientReading.Heat? = null, val outcome: Outcome? = null, val estimateGe360Id: String = "",
                     /** Solo per le reazioni dopo il si'. */
                     val mood: ClientMind.Mood? = null)

    data class Totals(val won: Int, val decided: Int, val wonValue: Double)

    /** Si contano solo quelli decisi: bozze e preventivi in attesa non sono ne' vinti ne' persi. */
    fun totals(quotes: List<Quote>): Totals {
        val won = quotes.filter { it.outcome == Outcome.WON }
        val lost = quotes.count { it.outcome == Outcome.REJECTED || it.outcome == Outcome.EXPIRED }
        return Totals(won.size, won.size + lost, won.sumOf { it.total.takeIf(Double::isFinite) ?: 0.0 })
    }

    /**
     * Passaggi di stato senza ripetizioni. [recorded] viene dallo storico del preventivo;
     * se non arriva allo stato di adesso (archivi vecchi o importati) si aggiunge l'ultimo.
     */
    fun steps(recorded: List<Step>, current: Step): List<Step> {
        val out = mutableListOf<Step>()
        (recorded.sortedBy { it.at }).forEach { if (out.lastOrNull()?.status != it.status) out += it }
        if (out.lastOrNull()?.status != current.status) out += current
        return out
    }

    /** Quando e' arrivato all'esito attuale: "accettato" resta la data del si', non quella di fine lavori. */
    fun since(steps: List<Step>): Long {
        val now = outcome(steps.last().status)
        return steps.takeLastWhile { outcome(it.status) == now }.first().at
    }

    fun quoteEntries(quote: Quote, steps: List<Step>): List<Entry> = steps.map { step ->
        val lost = outcome(step.status) == Outcome.REJECTED || outcome(step.status) == Outcome.EXPIRED
        Entry(step.at, Kind.QUOTE, when (step.status) {
            "Bozza" -> "Preventivo preparato"
            "Da controllare" -> "Preventivo da controllare"
            "Pronto" -> "Preventivo pronto"
            "Inviato" -> "Preventivo inviato"
            "Accettato" -> "Preventivo accettato"
            "Rifiutato" -> "Preventivo rifiutato"
            "Scaduto" -> "Scaduto senza risposta"
            "Lavoro iniziato" -> "Lavoro iniziato"
            "Completato" -> "Lavoro completato"
            else -> "Preventivo: " + step.status.lowercase()
        }, listOf(quote.work, "N. " + quote.number, if (lost && step == steps.last()) quote.reason else "")
            .filter { it.isNotBlank() }.joinToString(" · "), outcome = outcome(step.status), estimateGe360Id = quote.estimateGe360Id)
    }

    /** Un segnale con la sua ora e la nota scritta da Milan. */
    data class Mark(val signal: ClientReading.Signal, val at: Long, val on: LocalDate, val note: String = "")

    /** La temperatura com'era dopo ogni segnale: si vede quando si e' scaldata o raffreddata, e perche'. */
    fun heatEntries(quote: Quote, sentOn: LocalDate, profile: ClientProfile, overBudget: Boolean, marks: List<Mark>): List<Entry> {
        val ordered = marks.sortedBy { it.at }
        val start = ordered.firstOrNull()?.on?.let { if (it.isBefore(sentOn)) it else sentOn } ?: sentOn
        var before: ClientReading.Heat? = null
        return ordered.mapIndexed { index, mark ->
            val heat = ClientReading.read(start, profile, overBudget,
                ordered.take(index + 1).map { ClientReading.Seen(it.signal, it.on) }, mark.on).heat
            val title = when (before) {
                null -> "Temperatura: " + heat.label.lowercase()
                heat -> "Resta " + heat.label.lowercase()
                else -> "Da " + before!!.label.lowercase() + " a " + heat.label.lowercase()
            }
            before = heat
            Entry(mark.at, Kind.TEMPERATURE, title,
                listOf(mark.signal.label, quote.work, mark.note.trim()).filter { it.isNotEmpty() }.joinToString(" · "),
                heat = heat, estimateGe360Id = quote.estimateGe360Id)
        }
    }

    /** Una reazione come salvata tra i segnali di relazione. */
    data class Reacted(val at: Long, val relation: String, val reason: String, val detail: String)

    /** Dopo il si' la temperatura continua: contento, tranquillo o teso, e che cosa l'ha cambiata. */
    fun moodEntries(rows: List<Reacted>): List<Entry> {
        val known = mutableListOf<ClientMind.Reaction>()
        var before: ClientMind.Mood? = null
        return rows.sortedBy { it.at }.map { row ->
            val detail = row.detail.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
            val reaction = ClientMind.Reaction.of(row.reason) ?: return@map Entry(row.at, Kind.TEMPERATURE,
                "Relazione: " + row.relation.lowercase(), listOf(row.reason, detail).filter { it.isNotBlank() }.joinToString(" · "))
            known += reaction
            val mood = ClientMind.mood(known)
            val title = when (before) {
                null -> "Cliente " + mood.label.lowercase()
                mood -> "Resta " + mood.label.lowercase()
                else -> "Da " + before!!.label.lowercase() + " a " + mood.label.lowercase()
            }
            before = mood
            Entry(row.at, Kind.TEMPERATURE, title, listOf(reaction.label, detail).filter { it.isNotBlank() }.joinToString(" · "), mood = mood)
        }
    }

    const val RELATION_PREFIX = "Temperatura relazione: "
    fun relationChange(before: String, after: String): String = RELATION_PREFIX + "da $before a $after"

    private val quoteNote = Regex("^Preventivo .+ (rifiutato|scaduto|non acquisito)\\b.*")

    /**
     * Fatti scritti nella scheda cliente. Null per i segnali (hanno gia' la loro riga di
     * temperatura) e per gli esiti dei preventivi, gia' raccontati dal loro storico.
     */
    fun factEntry(at: Long, kind: String, description: String, knownNumbers: Set<String>): Entry? {
        val first = description.lineSequence().firstOrNull().orEmpty()
        if (knownNumbers.any { ClientReading.decode(description, it) != null }) return null
        if (quoteNote.matches(first) && knownNumbers.any { first.startsWith("Preventivo $it ") }) return null
        if (first.startsWith(RELATION_PREFIX))
            return Entry(at, Kind.TEMPERATURE, "Relazione " + first.removePrefix(RELATION_PREFIX).lowercase(), "Scelta a mano")
        return Entry(at, Kind.CONTACT, kind, description.trim())
    }

    /** Dal piu' recente; con [kind] solo quel tipo. */
    fun log(entries: List<Entry>, kind: Kind? = null): List<Entry> =
        entries.filter { kind == null || it.kind == kind }.sortedByDescending { it.at }
}
