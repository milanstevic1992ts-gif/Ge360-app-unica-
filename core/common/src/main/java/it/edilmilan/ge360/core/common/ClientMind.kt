package it.edilmilan.ge360.core.common

/**
 * Come ragiona un cliente, ricavato da quello che ha fatto o detto: in trattativa
 * ([ClientReading.Signal]), durante e dopo i lavori ([Reaction]) e quando ha detto no.
 *
 * Regola d'oro: ogni tratto porta il numero di volte e il fatto da cui viene. Una
 * volta sola e' un indizio, non un tratto. Solo comportamenti di lavoro. Regole
 * pure, con test ([ClientMindTest]).
 */
object ClientMind {
    /**
     * Che cosa ha fatto o detto dopo il si'. [relation] e' il segnale di relazione gia'
     * usato dal polso; [label] e' il testo salvato: quelli esistenti non si cambiano.
     */
    enum class Reaction(val label: String, val relation: String, val weight: Int) {
        // Com'era, a un tocco. Una volta fredda e' un'osservazione; due di fila fanno "Teso".
        WARMER("Più cordiale", "Positivo", 1),
        USUAL("Normale", "Neutro", 0),
        COLDER("Più freddo", "Dubbioso", -1),
        /** L'unica cosa che chiude una contestazione: un sorriso o un pagamento non riparano un difetto. */
        RESOLVED("Contestazione risolta", "Positivo", 1),
        HAPPY("Contenta/o", "Positivo", 2),
        ENTHUSIAST("Entusiasta del lavoro", "Positivo", 2),
        RECOMMENDS("Ci consiglia ad altri", "Positivo", 2),
        PAYS_ON_TIME("Ha pagato puntuale", "Positivo", 2),
        CHECKS("Controlla ogni dettaglio", "Neutro", 0),
        ASKS_TIMES("Chiede dei tempi", "Dubbioso", -1),
        PRICE_WORRY("Preoccupata/o dal prezzo", "Dubbioso", -1),
        CHANGES_MIND("Cambia idea sui lavori", "Dubbioso", -1),
        DELAY("Si lamenta dei ritardi", "Negativo", -2),
        COMPLAINS("Si lamenta", "Negativo", -2),
        PAYS_LATE("Paga in ritardo", "Negativo", -2),
        CONTESTS("Contesta un lavoro", "Teso", -3);

        companion object {
            fun of(label: String): Reaction? = values().firstOrNull { it.label == label }
            /** Solo l'impressione generale: il resto sono cose fatte o dette. */
            val IMPRESSIONS = listOf(WARMER, USUAL, COLDER)
        }
    }

    /** La temperatura dopo il si': non piu' "firmera'?" ma "e' contento?". */
    enum class Mood(val label: String) { HAPPY("Contento"), CALM("Tranquillo"), TENSE("Teso"), UNKNOWN("Da capire") }

    /** Dal piu' vecchio al piu' recente: conta soprattutto l'ultima reazione, quella prima pesa la meta'. */
    fun mood(reactions: List<Reaction>): Mood {
        val last = reactions.lastOrNull() ?: return Mood.UNKNOWN
        val score = last.weight * 2 + (reactions.dropLast(1).lastOrNull()?.weight ?: 0)
        return when { score >= 3 -> Mood.HAPPY; score <= -3 -> Mood.TENSE; else -> Mood.CALM }
    }

    enum class Trait(val label: String, val advice: String) {
        PRICE("Attento al prezzo", "Mostragli che cosa è compreso e concorda gli extra per iscritto prima di farli."),
        TIME("Tiene ai tempi", "Dagli date precise e, se slitta qualcosa, avvisalo tu per primo."),
        DETAIL("Vuole capire tutto", "Spiegagli le fasi e mandagli una foto a fine giornata."),
        SAFETY("Ha bisogno di sicurezza", "Digli in anticipo che cosa succede ogni giorno e come proteggi la casa."),
        TOGETHER("Decide insieme ad altri", "Parla con tutti quelli che decidono, non con uno solo."),
        SLOW("Rimanda le decisioni", "Chiudi ogni contatto con una data per il prossimo passo."),
        CHANGES("Cambia idea in corso", "Fagli confermare per iscritto misure e materiali prima di ordinare."),
        DISPUTES("Contesta", "Foto prima, durante e dopo. Controllate insieme ogni fase finita."),
        PAYS_LATE("Paga in ritardo", "Lega le rate alle fasi: prima l'incasso, poi la fase dopo."),
        PAYS_WELL("Paga puntuale", "Cliente affidabile: quando puoi dagli la precedenza."),
        FAN("Parla bene di te", "Chiedigli una recensione e se conosce qualcuno che deve fare lavori.")
    }

    data class Seen(val trait: Trait, val times: Int, /** Il fatto piu' recente. */ val fact: String) {
        val strong: Boolean get() = times >= 2
        fun evidence(): String = (if (times == 1) "Una volta" else "$times volte") + " · " + fact
    }

    /** Un fatto con la sua data; [trait] null = non dice niente sul modo di ragionare. */
    data class Fact(val at: Long, val trait: Trait?, val text: String)

    fun fact(at: Long, signal: ClientReading.Signal) = Fact(at, when (signal) {
        ClientReading.Signal.TOO_EXPENSIVE, ClientReading.Signal.COMPARES -> Trait.PRICE
        ClientReading.Signal.ASKS_START -> Trait.TIME
        ClientReading.Signal.ASKS_DETAILS -> Trait.DETAIL
        ClientReading.Signal.WORRIED -> Trait.SAFETY
        ClientReading.Signal.TALKS_AT_HOME -> Trait.TOGETHER
        ClientReading.Signal.POSTPONES, ClientReading.Signal.NO_ANSWER -> Trait.SLOW
        // Aspettare la banca e' una circostanza, non un modo di ragionare.
        ClientReading.Signal.WAITS_MONEY -> null
    }, signal.label)

    fun fact(at: Long, reaction: Reaction) = Fact(at, when (reaction) {
        Reaction.PRICE_WORRY -> Trait.PRICE
        Reaction.ASKS_TIMES, Reaction.DELAY -> Trait.TIME
        Reaction.CHECKS -> Trait.DETAIL
        Reaction.CHANGES_MIND -> Trait.CHANGES
        Reaction.CONTESTS -> Trait.DISPUTES
        Reaction.PAYS_LATE -> Trait.PAYS_LATE
        Reaction.PAYS_ON_TIME -> Trait.PAYS_WELL
        Reaction.ENTHUSIAST, Reaction.RECOMMENDS -> Trait.FAN
        // Generici: spostano la temperatura, ma non dicono perche'.
        Reaction.HAPPY, Reaction.COMPLAINS, Reaction.WARMER, Reaction.USUAL, Reaction.COLDER,
        Reaction.RESOLVED -> null
    }, reaction.label)

    private val lostNote = Regex("^Preventivo (.+?) (?:rifiutato|non acquisito) · motivo: (.+)$")

    /** Fatti dalla cronologia del cliente. Un preventivo perso conta una volta, con l'ultimo motivo segnato. */
    fun facts(timeline: List<Pair<Long, String>>): List<Fact> {
        val out = mutableListOf<Fact>()
        val lost = linkedMapOf<String, Fact>()
        timeline.sortedBy { it.first }.forEach { (at, description) ->
            val line = description.lineSequence().firstOrNull().orEmpty()
            val signal = ClientReading.signalOf(line)
            if (signal != null) out += fact(at, signal)
            else lostNote.matchEntire(line)?.let { match ->
                val reason = match.groupValues[2].substringBefore(" · ").trim()
                lost[match.groupValues[1]] = Fact(at, when (reason) { "Prezzo" -> Trait.PRICE; "Tempi" -> Trait.TIME; else -> null },
                    "Ha detto no: " + reason.lowercase())
            }
        }
        return out + lost.values
    }

    /** I tratti visti, prima quelli confermati piu' volte. */
    fun traits(facts: List<Fact>): List<Seen> = facts.filter { it.trait != null }.groupBy { it.trait!! }
        .map { (trait, rows) -> rows.maxByOrNull { it.at }!!.let { last -> Triple(Seen(trait, rows.size, last.text), last.at, trait) } }
        .sortedWith(compareByDescending<Triple<Seen, Long, Trait>> { it.first.times }.thenByDescending { it.second })
        .map { it.first }

    /** La mentalita' in una riga. Vuota se non si e' ancora visto niente. */
    fun headline(seen: List<Seen>): String {
        val strong = seen.filter { it.strong }.take(3)
        val shown = strong.ifEmpty { seen.take(2) }
        if (shown.isEmpty()) return ""
        return (if (strong.isEmpty()) "Primi indizi: " else "") +
            shown.joinToString(" · ") { it.trait.label.replaceFirstChar { c -> c.lowercase() } }
                .let { if (strong.isEmpty()) it else it.replaceFirstChar { c -> c.uppercase() } }
    }

    /**
     * Riempie solo le risposte che Milan non ha dato, e solo con tratti visti almeno
     * due volte: cosi' al prossimo preventivo il messaggio parte gia' giusto.
     */
    fun complete(profile: ClientProfile, seen: List<Seen>): ClientProfile {
        val strong = seen.filter { it.strong }.map { it.trait }
        val priority = strong.firstNotNullOfOrNull {
            when (it) { Trait.PRICE -> ClientProfile.Priority.PRICE; Trait.TIME -> ClientProfile.Priority.TIME
                Trait.SAFETY -> ClientProfile.Priority.TRUST; else -> null }
        }
        val style = strong.firstNotNullOfOrNull {
            when (it) { Trait.DETAIL -> ClientProfile.Style.PRECISE; Trait.SAFETY -> ClientProfile.Style.CAUTIOUS; else -> null }
        }
        return profile.copy(
            priority = if (profile.priority == ClientProfile.Priority.UNKNOWN) priority ?: profile.priority else profile.priority,
            style = if (profile.style == ClientProfile.Style.UNKNOWN) style ?: profile.style else profile.style,
            decider = if (profile.decider == ClientProfile.Decider.UNKNOWN && Trait.TOGETHER in strong) ClientProfile.Decider.FAMILY else profile.decider)
    }
}
