package it.edilmilan.ge360.core.common

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Leggere il cliente dopo il preventivo: che cosa ha detto o fatto, quanto e'
 * vicino al si' e quale dubbio lo frena.
 *
 * Si parte solo da fatti segnati da Milan (un tocco dopo la telefonata o il
 * messaggio) e dal profilo compilato al sopralluogo. Senza fatti la risposta e'
 * "Da capire", non un'ipotesi. Regole pure, con test ([ClientReadingTest]).
 */
object ClientReading {
    /** Il dubbio da sciogliere: decide cosa dire. */
    enum class Doubt(val label: String) {
        READY("Pronto a partire"), PRICE("Il prezzo"), TOGETHER("Deve parlarne con altri"), COMPARING("Sta confrontando"),
        WORRY("Ha paura di sporco, tempi o sorprese"), FUNDS("Aspetta i soldi"), LATER("Non è il momento"),
        SILENCE("Non risponde"), UNKNOWN("Ancora da capire")
    }

    /**
     * Un segnale del cliente. [weight] sposta la temperatura; [nextDays] e' quando
     * risentirlo: presto se e' caldo, piu' in la' se ha chiesto tempo.
     */
    enum class Signal(val label: String, val doubt: Doubt, val weight: Int, val nextDays: Int) {
        ASKS_START("Chiede quando si inizia", Doubt.READY, 3, 0),
        ASKS_DETAILS("Fa domande sui lavori", Doubt.UNKNOWN, 2, 0),
        TOO_EXPENSIVE("Dice che è caro", Doubt.PRICE, 0, 1),
        TALKS_AT_HOME("Ne parla in casa", Doubt.TOGETHER, 1, 3),
        COMPARES("Sente altre imprese", Doubt.COMPARING, 0, 1),
        WORRIED("Teme sporco, tempi o sorprese", Doubt.WORRY, 0, 1),
        WAITS_MONEY("Aspetta soldi, mutuo o bonus", Doubt.FUNDS, 0, 14),
        POSTPONES("Vuole rimandare", Doubt.LATER, -2, 30),
        NO_ANSWER("Legge e non risponde", Doubt.SILENCE, -2, 3)
    }

    data class Seen(val signal: Signal, val on: LocalDate)

    enum class Heat(val label: String) { HOT("Calda"), WARM("Tiepida"), COLD("Fredda"), UNKNOWN("Da capire") }

    data class Reading(val heat: Heat, val doubt: Doubt, val reasons: List<String>, val last: Seen?)

    private const val PREFIX = "Segnale: "

    /** Come si scrive nello storico del cliente, legato al preventivo. La nota resta solo li'. */
    fun encode(signal: Signal, estimateNumber: String, note: String = ""): String =
        PREFIX + signal.label + " · preventivo " + estimateNumber.trim() +
            note.trim().let { if (it.isEmpty()) "" else "\n$it" }

    /** Il segnale di una riga, di qualunque preventivo sia. */
    fun signalOf(line: String): Signal? = if (!line.startsWith(PREFIX)) null
        else Signal.values().firstOrNull { line.startsWith(PREFIX + it.label + " · preventivo ") }

    /** Null se la riga non e' un segnale di questo preventivo. */
    fun decode(description: String, estimateNumber: String): Signal? {
        val line = description.lineSequence().firstOrNull().orEmpty()
        if (!line.startsWith(PREFIX)) return null
        return Signal.values().firstOrNull { line == PREFIX + it.label + " · preventivo " + estimateNumber.trim() }
    }

    fun read(sentOn: LocalDate, profile: ClientProfile, overBudget: Boolean, seen: List<Seen>, today: LocalDate): Reading {
        val valid = seen.filter { !it.on.isAfter(today) && !it.on.isBefore(sentOn) }.sortedBy { it.on }
        val last = valid.lastOrNull()
        val pace = FollowUpStrategy.sequenceDays(profile.pace)
        // Il silenzio si conta dall'ultima volta che il cliente si e' fatto vivo.
        val lastVoice = valid.lastOrNull { it.signal != Signal.NO_ANSWER }?.on ?: sentOn
        val quiet = ChronoUnit.DAYS.between(lastVoice, today).coerceAtLeast(0)
        val waiting = last != null && last.signal.nextDays >= 14 &&
            ChronoUnit.DAYS.between(last.on, today) <= last.signal.nextDays
        val longSilence = quiet > pace[1] && !waiting

        val reasons = mutableListOf<String>()
        if (last != null) reasons += last.signal.label + when (ChronoUnit.DAYS.between(last.on, today)) {
            0L -> " (oggi)"; 1L -> " (ieri)"; else -> " (${ChronoUnit.DAYS.between(last.on, today)} giorni fa)"
        }
        if (longSilence) reasons += "Nessuna notizia da $quiet giorni"
        if (overBudget) reasons += "Il totale supera il budget che ha detto"

        val heat = when {
            last == null && !longSilence -> Heat.UNKNOWN
            else -> {
                // Conta soprattutto l'ultimo segnale; quello prima pesa la meta'.
                val previous = valid.dropLast(1).lastOrNull()?.signal?.weight ?: 0
                val score = (last?.signal?.weight ?: 0) * 2 + previous +
                    (if (longSilence) -4 else 0) + (if (overBudget) -1 else 0)
                when { score >= 3 -> Heat.HOT; score <= -2 -> Heat.COLD; else -> Heat.WARM }
            }
        }
        val doubt = when {
            last != null && last.signal.doubt != Doubt.UNKNOWN && !(longSilence && last.signal.weight > 0) -> last.signal.doubt
            longSilence -> Doubt.SILENCE
            // Sta facendo domande: prima si risponde a quelle, poi si pensa al resto.
            last?.signal == Signal.ASKS_DETAILS -> Doubt.UNKNOWN
            else -> expected(profile, overBudget)
        }
        return Reading(heat, doubt, reasons, last)
    }

    /** Il dubbio piu' probabile dal profilo, prima che lo dica: serve ad arrivarci preparati. */
    fun expected(profile: ClientProfile, overBudget: Boolean): Doubt = when {
        overBudget || profile.priority == ClientProfile.Priority.PRICE -> Doubt.PRICE
        profile.style == ClientProfile.Style.CAUTIOUS || profile.priority == ClientProfile.Priority.TRUST -> Doubt.WORRY
        profile.decider in setOf(ClientProfile.Decider.COUPLE, ClientProfile.Decider.FAMILY, ClientProfile.Decider.ADMIN) -> Doubt.TOGETHER
        else -> Doubt.UNKNOWN
    }

    /** Il giorno in cui risentirlo dopo un segnale, mai nel fine settimana. */
    fun nextContact(signal: Signal, today: LocalDate): LocalDate = FollowUpStrategy.weekday(today.plusDays(signal.nextDays.toLong()))

    /** Da evitare con questo dubbio: l'errore che fa perdere il lavoro. */
    fun avoid(doubt: Doubt): String = when (doubt) {
        Doubt.READY -> "Non rimandare: rispondi oggi con una data vera."
        Doubt.PRICE -> "Non offrire subito uno sconto. Chiedi prima rispetto a cosa gli sembra alto."
        Doubt.TOGETHER -> "Non spingere chi hai davanti a decidere da solo."
        Doubt.COMPARING -> "Non parlare male degli altri. Aiutalo a confrontare le stesse cose."
        Doubt.WORRY -> "Non dire «non si preoccupi». Spiega che cosa farai, passo per passo."
        Doubt.FUNDS -> "Non insistere sulla firma. Fatti dire quando avrà la risposta."
        Doubt.LATER -> "Non chiudere la porta. Fatti dare un periodo."
        Doubt.SILENCE -> "Non rimandare lo stesso messaggio. Fai una domanda facile, o chiama."
        Doubt.UNKNOWN -> "Non chiedere solo «ha deciso?». Chiedi che cosa non lo convince."
    }

    /** Se ti dice… / rispondi… Le prime sono le piu' probabili con questo dubbio. */
    fun replies(doubt: Doubt): List<Pair<String, String>> {
        val price = "È troppo caro" to "La capisco. Le sembra alto rispetto al budget che aveva in mente o rispetto a un altro preventivo?"
        val lower = "Ho un preventivo più basso" to "Fa bene a confrontare. Se vuole guardiamo insieme se dentro ci sono le stesse cose, così decide sapendo che cosa paga."
        val discount = "Mi fa uno sconto?" to "Preferisco non abbassare il prezzo togliendo qualità. Mi dica a che cifra pensava e vediamo insieme che cosa si può fare."
        val think = "Ci devo pensare" to "Certo, è giusto. Di solito ci si pensa per il prezzo, per i tempi o per parlarne in casa: nel suo caso che cosa le manca per decidere?"
        val home = "Devo parlarne in casa" to "Giusto. Se vi è utile passo quando ci siete tutti, così rispondo subito alle domande."
        val start = "Quando potete iniziare?" to "Guardo il calendario e le do una data precisa. Se le va bene, la blocco per lei?"
        val dirt = "Ho paura del disordine in casa" to "È la preoccupazione di molti. Le spiego come proteggiamo gli ambienti e in che ordine lavoriamo, così sa che cosa succede ogni giorno."
        val long = "Quanto dura?" to "Le preparo le fasi con i giorni previsti, così può organizzarsi. C'è un periodo in cui per lei è più comodo?"
        val later = "Per ora rimando" to "Va benissimo. In che periodo le piacerebbe farlo? La ricontatto io al momento giusto."
        val money = "Aspetto la banca" to "Nessun problema. Quando pensa di avere una risposta? La risento quel giorno."
        val other = "Ho scelto un'altra impresa" to "La ringrazio per avermelo detto. Posso chiederle che cosa ha fatto la differenza? Mi aiuta a migliorare."
        return when (doubt) {
            Doubt.READY -> listOf(start, long, discount)
            Doubt.PRICE -> listOf(price, discount, lower)
            Doubt.TOGETHER -> listOf(home, think, price)
            Doubt.COMPARING -> listOf(lower, discount, other)
            Doubt.WORRY -> listOf(dirt, long, think)
            Doubt.FUNDS -> listOf(money, later, start)
            Doubt.LATER -> listOf(later, think, price)
            Doubt.SILENCE -> listOf(think, later, other)
            Doubt.UNKNOWN -> listOf(think, price, start)
        }
    }
}
