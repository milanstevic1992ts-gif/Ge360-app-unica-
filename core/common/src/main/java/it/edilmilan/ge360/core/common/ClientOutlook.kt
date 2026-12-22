package it.edilmilan.ge360.core.common

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Previsioni e consigli della scheda cliente. Ogni riga nasce da un fatto scritto
 * negli archivi e lo dice; se i dati non bastano non si inventa una percentuale.
 * Regole pure, con test ([ClientOutlookTest]).
 */
object ClientOutlook {
    enum class Level { HIGH, WATCH, GOOD }

    /** [move] e' la prossima mossa; vuota se non c'e' niente da fare. */
    data class Risk(val level: Level, val title: String, val because: String, val move: String = "",
                    /** Si chiude con «Segna risolta». */ val contested: Boolean = false)

    data class Extra(val work: String, val cents: Long, val askedOn: LocalDate)
    /** Una rata gia' chiesta e non ancora chiusa. */
    data class Payment(val title: String, val askedOn: LocalDate)
    data class Job(
        val id: String, val title: String,
        /** Programmato, in corso o sospeso. */
        val open: Boolean, val running: Boolean,
        val progress: Int? = null, val start: LocalDate? = null, val end: LocalDate? = null,
        val extras: List<Extra> = emptyList(), val payments: List<Payment> = emptyList(),
        val total: Long? = null, val paid: Long = 0, val margin: Long? = null
    )
    data class Promise(val text: String, val due: LocalDate, val doneOn: LocalDate?, /** Voce di agenda. */ val id: String = "")
    data class Person(
        val profile: ClientProfile = ClientProfile(), val mind: List<ClientMind.Seen> = emptyList(),
        val mood: ClientMind.Mood = ClientMind.Mood.UNKNOWN, val lastContact: LocalDate? = null,
        /** Ultima contestazione segnata e non ancora risolta. */
        val contestedOn: LocalDate? = null, val promises: List<Promise> = emptyList()
    )

    const val LATE_PAYMENT_DAYS = 7L
    const val SILENCE_DAYS = 7L
    const val BEHIND_POINTS = 20
    const val MIN_SIMILAR = 10
    private val day = DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)

    /** Prima quelli gravi. Le soglie sono poche e scritte qui sopra, per poterle cambiare. */
    fun risks(today: LocalDate, person: Person, job: Job?): List<Risk> {
        val out = mutableListOf<Risk>()
        person.promises.filter { it.doneOn == null && it.due.isBefore(today) }.minByOrNull { it.due }?.let {
            out += Risk(Level.HIGH, "Promessa scaduta: " + it.text, "Era per il " + it.due.format(day), "Oggi: " + it.text)
        }
        person.contestedOn?.let {
            out += Risk(Level.HIGH, "Contestazione da chiudere", "Segnata il " + it.format(day) + ", non ancora risolta",
                "Vai a vedere e fissa la data della sistemazione", contested = true)
        }
        if (job != null && job.open) {
            job.extras.sortedBy { it.askedOn }.forEach {
                val name = it.work + ", " + FollowUpStrategy.euro(it.cents / 100.0)
                out += Risk(if (job.running) Level.HIGH else Level.WATCH, (if (it.cents < 0) "Modifica senza conferma: " else "Extra senza conferma: ") + name,
                    "Chiesto " + ago(it.askedOn, today), "Fatti confermare prima di iniziare: $name")
            }
            val end = job.end
            val key = person.profile.keyOn
            val unfinished = (job.progress ?: 0) < 100
            if (end != null && unfinished) {
                val start = job.start
                if (end.isBefore(today)) out += Risk(Level.HIGH, "Fine lavori superata", "Era prevista il " + end.format(day),
                    "Dagli una nuova data prima che la chieda")
                else if (job.running && job.progress != null && start != null && start.isBefore(end) && !today.isBefore(start)) {
                    val passed = (ChronoUnit.DAYS.between(start, today) * 100 / ChronoUnit.DAYS.between(start, end)).toInt()
                    if (passed - job.progress >= BEHIND_POINTS) out += Risk(Level.WATCH, "Possibile ritardo",
                        "Passato il $passed% dei giorni, lavori al ${job.progress}%", "Controlla la data di fine e avvisalo se slitta")
                }
                if (key != null && !key.isBefore(today) && end.isAfter(key)) out += Risk(Level.HIGH, "I lavori finiscono dopo la sua data",
                    person.profile.keyWhat.trim().ifBlank { "Data importante" } + " il " + key.format(day) + ", fine lavori il " + end.format(day),
                    "Parlane adesso: che cosa gli serve pronto per quel giorno?")
            }
            if (job.running) {
                val last = person.lastContact
                val quiet = last?.let { ChronoUnit.DAYS.between(it, today) }
                if (quiet != null && quiet >= SILENCE_DAYS) out += Risk(Level.WATCH, "Non lo senti da $quiet giorni",
                    "Ultimo contatto segnato il " + last.format(day), "Mandagli due foto e dove siete arrivati")
            }
        }
        val late = job?.payments.orEmpty().filter { ChronoUnit.DAYS.between(it.askedOn, today) >= LATE_PAYMENT_DAYS }.minByOrNull { it.askedOn }
        val slowPayer = person.mind.any { it.trait == ClientMind.Trait.PAYS_LATE && it.strong }
        if (late != null) out += Risk(if (slowPayer) Level.HIGH else Level.WATCH, "Pagamento da verificare: " + late.title,
            "Chiesto " + ago(late.askedOn, today) + if (slowPayer) ", e altre volte ha pagato in ritardo" else "",
            "Controlla se è arrivato, poi chiedi")
        if (person.mood == ClientMind.Mood.TENSE && person.contestedOn == null) out += Risk(Level.WATCH, "Cliente teso",
            "Dalle ultime cose segnate", "Chiedigli se c'è qualcosa da sistemare prima di andare avanti")
        if (late == null && job != null && job.paid > 0 && person.mind.any { it.trait == ClientMind.Trait.PAYS_WELL })
            out += Risk(Level.GOOD, "Pagamenti senza segnali di rischio", "Ha già pagato puntuale")
        return out.sortedBy { it.level }
    }

    private fun ago(date: LocalDate, today: LocalDate): String = when (val days = ChronoUnit.DAYS.between(date, today)) {
        0L -> "oggi"; 1L -> "ieri"; else -> "$days giorni fa"
    }

    /** Quando e' nata la contestazione ancora aperta, null se non ce n'e'. [rows] dalla piu' vecchia. */
    fun contestedAt(rows: List<Pair<Long, ClientMind.Reaction>>): Long? {
        val last = rows.indexOfLast { it.second == ClientMind.Reaction.CONTESTS }
        return if (last < 0 || rows.drop(last + 1).any { it.second == ClientMind.Reaction.RESOLVED }) null else rows[last].first
    }

    /** L'ultima impressione per gli auguri: chi e' teso o ha una contestazione aperta non li riceve. */
    fun greetingSignal(rows: List<Pair<Long, ClientMind.Reaction>>, last: String?): String? =
        if (contestedAt(rows) != null || ClientMind.mood(rows.map { it.second }) == ClientMind.Mood.TENSE) GreetingAudience.TENSE else last

    /** Promesse mantenute su quelle gia' da giudicare: fatte, oppure scadute. */
    fun kept(promises: List<Promise>, today: LocalDate): Pair<Int, Int> {
        val judged = promises.filter { it.doneOn != null || it.due.isBefore(today) }
        return judged.count { it.doneOn != null && !it.doneOn.isAfter(it.due) } to judged.size
    }

    /** Com'e' andata con lavori dello stesso tipo. Sotto [MIN_SIMILAR] casi non si dice una percentuale. */
    data class Chance(val won: Int, val total: Int) {
        val enough: Boolean get() = total >= MIN_SIMILAR
        val percent: Int get() = if (total == 0) 0 else won * 100 / total
        fun title(): String = if (enough) "$won su $total accettati ($percent%)" else "Non ancora calcolabile"
        fun because(): String = if (enough) "È la media dei tuoi preventivi simili, non una certezza su questo cliente"
            else "Servono $MIN_SIMILAR preventivi simili conclusi. Ora " + if (total == 1) "è 1" else "sono $total"
    }

    fun chance(outcomes: List<ClientStory.Outcome>): Chance {
        val lost = outcomes.count { it == ClientStory.Outcome.REJECTED || it == ClientStory.Outcome.EXPIRED }
        val won = outcomes.count { it == ClientStory.Outcome.WON }
        return Chance(won, won + lost)
    }

    /** Un punto del grafico: 2 in alto, 0 in basso. */
    data class Point(val level: Int, val on: LocalDate)
    val MOOD_LEVELS = listOf("Contento", "Tranquillo", "Teso")
    val HEAT_LEVELS = listOf("Calda", "Tiepida", "Fredda")

    fun level(mood: ClientMind.Mood): Int? = when (mood) {
        ClientMind.Mood.HAPPY -> 2; ClientMind.Mood.CALM -> 1; ClientMind.Mood.TENSE -> 0; ClientMind.Mood.UNKNOWN -> null
    }
    fun level(heat: ClientReading.Heat): Int? = when (heat) {
        ClientReading.Heat.HOT -> 2; ClientReading.Heat.WARM -> 1; ClientReading.Heat.COLD -> 0; ClientReading.Heat.UNKNOWN -> null
    }

    /** Un punto al giorno, l'ultimo: gli altri della stessa visita sono passaggi. */
    fun points(rows: List<Pair<LocalDate, Int?>>, max: Int = 6): List<Point> =
        rows.mapNotNull { (on, level) -> level?.let { on to it } }.groupBy { it.first }.toSortedMap()
            .map { (on, same) -> Point(same.last().second, on) }.takeLast(max)

    /** Di che cosa parla piu' spesso, dai tratti gia' contati. */
    fun topics(mind: List<ClientMind.Seen>): List<Pair<String, Int>> = mind.mapNotNull { seen ->
        when (seen.trait) {
            ClientMind.Trait.PRICE -> "Prezzo"
            ClientMind.Trait.TIME -> "Tempi"
            ClientMind.Trait.DETAIL -> "Dettagli dei lavori"
            ClientMind.Trait.SAFETY -> "Sporco e sorprese"
            ClientMind.Trait.CHANGES -> "Modifiche"
            ClientMind.Trait.DISPUTES -> "Contestazioni"
            else -> null
        }?.let { it to seen.times }
    }.sortedByDescending { it.second }

    /** [on] quando farlo; null se vale per il prossimo lavoro. */
    data class Advice(val text: String, val because: String, val on: LocalDate? = null)

    fun short(today: LocalDate, person: Person, job: Job?): List<Advice> {
        val out = mutableListOf<Advice>()
        val profile = person.profile
        if (job?.open == true && (job.progress ?: 0) in 80..99) out += Advice("Prima del saldo fate un giro insieme",
            "Lavori al ${job.progress}%: i dubbi si chiudono sul posto")
        if (profile.avoid.isNotBlank()) out += Advice("Digli come eviti questo: " + profile.avoid.trim(), "L'ha detto al sopralluogo")
        profile.keyOn?.takeIf { !it.isBefore(today) }?.let {
            out += Advice("Confermagli che cosa sarà pronto per il " + it.format(day),
                profile.keyWhat.trim().ifBlank { "Data importante detta al sopralluogo" })
        }
        val strong = person.mind.filter { it.strong }
        out += strong.map { Advice(it.trait.advice, it.trait.label + ": " + it.evidence().replaceFirstChar { c -> c.lowercase() }) }
        if (strong.isEmpty()) when (profile.priority) {
            ClientProfile.Priority.PRICE -> ClientMind.Trait.PRICE.advice
            ClientProfile.Priority.TIME -> ClientMind.Trait.TIME.advice
            ClientProfile.Priority.TRUST -> ClientMind.Trait.SAFETY.advice
            ClientProfile.Priority.QUALITY -> "Mandagli foto dei dettagli finiti mentre il lavoro avanza."
            ClientProfile.Priority.UNKNOWN -> null
        }?.let { out += Advice(it, "Dal sopralluogo: per lui conta " + profile.priority.label.lowercase()) }
        return out.take(4)
    }

    data class Lost(val work: String, val outcome: String, val on: LocalDate)

    fun long(today: LocalDate, person: Person, /** Fine lavori dell'ultimo cantiere, prevista o vera. */ end: LocalDate?,
             lost: List<Lost>): List<Advice> {
        val out = mutableListOf<Advice>()
        if (end != null) {
            if (!end.plusDays(30).isBefore(today)) out += Advice(
                if (person.mood == ClientMind.Mood.TENSE || person.contestedOn != null) "Chiudi quello che lo preoccupa, poi chiedi la recensione"
                else "Chiedi la recensione",
                "3 giorni dopo la fine lavori, " + end.format(day), future(end.plusDays(3), today))
            val check = end.plusMonths(6)
            if (!check.isBefore(today)) out += Advice("Chiedi se è tutto a posto", "Sei mesi dopo la fine lavori: mostri che ci sei anche dopo", future(check, today))
        }
        lost.filter { ChronoUnit.DAYS.between(it.on, today) >= 60 }.sortedByDescending { it.on }.take(2).forEach {
            out += Advice("Risentilo per " + it.work, it.outcome, future(it.on.plusMonths(6), today))
        }
        person.mind.filter { it.strong }.forEach { seen ->
            when (seen.trait) {
                ClientMind.Trait.PRICE -> "Prossimo preventivo: scrivi bene che cosa è compreso"
                ClientMind.Trait.TIME -> "Prossimo preventivo: metti date con un po' di margine"
                ClientMind.Trait.CHANGES -> "Prossimo lavoro: materiali e misure confermati per iscritto prima di ordinare"
                ClientMind.Trait.DISPUTES -> "Prossimo lavoro: foto di ogni fase e controllo insieme"
                ClientMind.Trait.PAYS_LATE -> "Prossimo lavoro: rate legate alle fasi"
                ClientMind.Trait.PAYS_WELL -> "Quando torna, dagli la precedenza"
                ClientMind.Trait.FAN -> "Chiedigli se conosce qualcuno che deve fare lavori"
                else -> null
            }?.let { out += Advice(it, seen.trait.label + ": " + seen.evidence().replaceFirstChar { c -> c.lowercase() }) }
        }
        return out.take(6)
    }

    private fun future(on: LocalDate, today: LocalDate): LocalDate = FollowUpStrategy.weekday(maxOf(on, today.plusDays(1)))

    /** Quanto fidarsi: poche righe segnate = indicazioni. */
    fun basis(contacts: Int, jobs: Int): String = "Basati su " + (if (contacts == 1) "1 contatto" else "$contacts contatti") + " e " +
        (if (jobs == 1) "1 cantiere" else "$jobs cantieri") + if (contacts < 10 || jobs < 2) ": sono indicazioni, non certezze." else "."
}
