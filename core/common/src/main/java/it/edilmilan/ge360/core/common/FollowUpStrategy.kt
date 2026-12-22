package it.edilmilan.ge360.core.common

import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Passo 2 — profilo del cliente. Sei risposte a un tocco, salvate nella
 * scheda cliente come testo "chiave=valore;…" (niente JSON: si legge anche nei
 * test JVM e resta leggibile nei backup).
 */
data class ClientProfile(
    val decider: Decider = Decider.UNKNOWN,
    val priority: Priority = Priority.UNKNOWN,
    val channel: Channel = Channel.UNKNOWN,
    val pace: Pace = Pace.UNKNOWN,
    val budget: Budget = Budget.UNKNOWN,
    val style: Style = Style.UNKNOWN,
    /** Parole di Milan: restano nella scheda, non entrano in [summary] che viene letto dall'IA locale. */
    val avoid: String = "",
    val keyWhat: String = "",
    /** AAAA-MM-GG, vuota se non l'ha detta. */
    val keyDate: String = ""
) {
    /** Com'e' fatto quando decide. [cue] dice da cosa si riconosce: si segna quello che si e' visto. */
    enum class Style(val code: String, val label: String, val cue: String) {
        UNKNOWN("", "Non so", ""),
        DIRECT("direct", "Va al sodo", "risponde breve, chiede subito prezzo e data"),
        PRECISE("precise", "Vuole capire tutto", "fa molte domande, legge le voci, chiede i materiali"),
        FRIENDLY("friendly", "Gli piace parlare", "racconta di sé, preferisce la voce ai messaggi"),
        CAUTIOUS("cautious", "Ha paura di sbagliare", "parla di brutte esperienze, chiede garanzie, rimanda")
    }
    enum class Decider(val code: String, val label: String) {
        UNKNOWN("", "Non so"), ALONE("alone", "Da solo/a"), COUPLE("couple", "In coppia"),
        FAMILY("family", "Con la famiglia"), ADMIN("admin", "Amministratore")
    }
    enum class Priority(val code: String, val label: String) {
        UNKNOWN("", "Non so"), PRICE("price", "Prezzo"), TIME("time", "Tempi"),
        QUALITY("quality", "Qualità"), TRUST("trust", "Fiducia")
    }
    enum class Channel(val code: String, val label: String) {
        UNKNOWN("", "Non so"), WHATSAPP("whatsapp", "WhatsApp"), PHONE("phone", "Telefono"), IN_PERSON("person", "Di persona")
    }
    enum class Pace(val code: String, val label: String) {
        UNKNOWN("", "Non so"), FAST("fast", "Subito"), THINKS("thinks", "Ci pensa"), SLOW("slow", "Molto lento/a")
    }
    /** [max] in euro; null = senza limite superiore. */
    enum class Budget(val code: String, val label: String, val max: Double?) {
        UNKNOWN("", "Non detto", null), UNDER_5K("lt5", "< 5.000 €", 5_000.0),
        FROM_5_TO_10K("5to10", "5–10.000 €", 10_000.0), OVER_10K("gt10", "> 10.000 €", null)
    }

    val isEmpty: Boolean get() = this == ClientProfile()

    fun encode(): String = listOf("decider" to decider.code, "priority" to priority.code, "channel" to channel.code,
        "pace" to pace.code, "budget" to budget.code, "style" to style.code,
        "avoid" to pack(avoid), "keyWhat" to pack(keyWhat), "keyDate" to (keyOn?.toString() ?: "")).filter { it.second.isNotBlank() }
        .joinToString(";") { "${it.first}=${it.second}" }

    val keyOn: LocalDate? get() = runCatching { LocalDate.parse(keyDate) }.getOrNull()

    /** "Vuole evitare: polvere in casa", "Data importante: trasloco, 31 marzo 2027". */
    fun remember(): List<String> = listOfNotNull(
        avoid.trim().takeIf { it.isNotEmpty() }?.let { "Vuole evitare: $it" },
        listOfNotNull(keyWhat.trim().takeIf { it.isNotEmpty() },
            keyOn?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN))).joinToString(", ")
            .takeIf { it.isNotEmpty() }?.let { "Data importante: $it" })

    /** "Attenta al prezzo · decide in coppia · ci pensa" */
    fun summary(): String = listOfNotNull(
        when (priority) { Priority.PRICE -> "Attento/a al prezzo"; Priority.TIME -> "Ha fretta"
            Priority.QUALITY -> "Cerca la qualità"; Priority.TRUST -> "Vuole fidarsi"; else -> null },
        when (decider) { Decider.COUPLE -> "decide in coppia"; Decider.FAMILY -> "decide con la famiglia"
            Decider.ADMIN -> "decide l'amministratore"; Decider.ALONE -> "decide da solo/a"; else -> null },
        when (pace) { Pace.FAST -> "decide in fretta"; Pace.THINKS -> "ci pensa"; Pace.SLOW -> "decide con calma"; else -> null },
        when (style) { Style.DIRECT -> "va al sodo"; Style.PRECISE -> "vuole capire tutto"
            Style.FRIENDLY -> "gli piace parlare"; Style.CAUTIOUS -> "ha paura di sbagliare"; else -> null }
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }

    companion object {
        const val TEXT_MAX = 200
        // Il testo libero puo' contenere ";" o "=", che separano le risposte.
        private fun pack(text: String): String = java.net.URLEncoder.encode(text.trim().take(TEXT_MAX), "UTF-8")
        private fun unpack(text: String?): String = runCatching { java.net.URLDecoder.decode(text.orEmpty(), "UTF-8") }.getOrDefault("")

        fun decode(value: String): ClientProfile {
            val map = value.split(';').mapNotNull { part ->
                part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
            }.toMap()
            fun <E> pick(values: Array<E>, key: String, code: (E) -> String, fallback: E): E =
                values.firstOrNull { code(it) == map[key] && map[key].orEmpty().isNotBlank() } ?: fallback
            return ClientProfile(
                pick(Decider.values(), "decider", { it.code }, Decider.UNKNOWN),
                pick(Priority.values(), "priority", { it.code }, Priority.UNKNOWN),
                pick(Channel.values(), "channel", { it.code }, Channel.UNKNOWN),
                pick(Pace.values(), "pace", { it.code }, Pace.UNKNOWN),
                pick(Budget.values(), "budget", { it.code }, Budget.UNKNOWN),
                pick(Style.values(), "style", { it.code }, Style.UNKNOWN),
                unpack(map["avoid"]), unpack(map["keyWhat"]),
                map["keyDate"].orEmpty().takeIf { runCatching { LocalDate.parse(it) }.isSuccess }.orEmpty()
            )
        }
    }
}

/**
 * Passo 2 — strategia di sollecito dopo l'invio del preventivo.
 *
 * Regole fisse, prevedibili e testate. Il messaggio che producono e' sempre
 * disponibile, anche senza rete; Qwen (se collegato) lo puo' solo riscrivere
 * partendo dagli stessi fatti. Regola d'oro: nessun importo, sconto o data che
 * non venga dai dati.
 */
object FollowUpStrategy {
    /** Fatti noti su preventivo e cliente: la base sia delle regole sia di Qwen. */
    data class Facts(
        val firstName: String,
        val fullName: String,
        val estimateTitle: String,
        val estimateNumber: String,
        val total: Double,
        val sentOn: LocalDate,
        val profile: ClientProfile,
        /** Variante piu' economica gia' preparata: titolo e risparmio reale in euro. */
        val cheaperVariant: Pair<String, Double>? = null,
        /** Prima data libera reale per iniziare, se nota. */
        val possibleStart: LocalDate? = null,
        /** Quello che il cliente ha detto o fatto dopo l'invio. */
        val seen: List<ClientReading.Seen> = emptyList(),
        /** Fino a quando vale il preventivo, se noto. */
        val validUntil: LocalDate? = null
    ) {
        val overBudget: Boolean get() = profile.budget.max?.let { total > it } == true
    }

    enum class Step(val label: String) { FIRST("1° ricontatto"), SECOND("2° ricontatto"), CLOSING("Chiusura gentile") }
    enum class Variant(val label: String) { STANDARD("Standard"), SHORT("Più breve"), FORMAL("Più formale") }

    data class Plan(
        val step: Step,
        val dueOn: LocalDate,
        val channel: ClientProfile.Channel,
        val headline: String,
        val why: String,
        val tags: List<String>,
        val message: String,
        /** Importi ammessi nel messaggio: Qwen non puo' citarne altri. */
        val allowedAmounts: Set<String>,
        val reading: ClientReading.Reading,
        /** L'obiettivo di questo contatto: uno solo. */
        val goal: String
    )

    /** Giorni dall'invio per 1°, 2° ricontatto e chiusura, secondo il ritmo del cliente. */
    fun sequenceDays(pace: ClientProfile.Pace): List<Int> = when (pace) {
        ClientProfile.Pace.FAST -> listOf(2, 5, 12)
        ClientProfile.Pace.SLOW -> listOf(7, 14, 30)
        else -> listOf(4, 10, 21)
    }

    /** Le tre date, mai di sabato o domenica. */
    fun sequence(sentOn: LocalDate, pace: ClientProfile.Pace): List<Pair<Step, LocalDate>> =
        Step.values().zip(sequenceDays(pace)).map { (step, days) -> step to weekday(sentOn.plusDays(days.toLong())) }

    fun weekday(day: LocalDate): LocalDate = when (day.dayOfWeek) {
        DayOfWeek.SATURDAY -> day.plusDays(2)
        DayOfWeek.SUNDAY -> day.plusDays(1)
        else -> day
    }

    /** Il passo da fare a [today]: l'ultimo la cui data e' arrivata (o il primo, se nessuno). */
    fun currentStep(facts: Facts, today: LocalDate): Pair<Step, LocalDate> {
        val seq = sequence(facts.sentOn, facts.profile.pace)
        val byDate = seq.lastOrNull { !it.second.isAfter(today) } ?: seq.first()
        // Se si e' appena fatto vivo non e' il momento dei saluti: la conversazione e' aperta.
        val alive = facts.seen.any { it.signal != ClientReading.Signal.NO_ANSWER && !it.on.isAfter(today) &&
            ChronoUnit.DAYS.between(it.on, today) <= 10 }
        return if (byDate.first == Step.CLOSING && alive) seq[1] else byDate
    }

    fun euro(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value).replace(",00", "")

    fun plan(facts: Facts, today: LocalDate, variant: Variant = Variant.STANDARD): Plan {
        val (step, stepDay) = currentStep(facts, today)
        val p = facts.profile
        val reading = ClientReading.read(facts.sentOn, p, facts.overBudget, facts.seen, today)
        val doubt = reading.doubt
        val due = reading.last?.let { ClientReading.nextContact(it.signal, it.on) } ?: stepDay
        val wantsVoice = p.channel == ClientProfile.Channel.PHONE || p.style == ClientProfile.Style.FRIENDLY
        val channel = when {
            p.channel == ClientProfile.Channel.IN_PERSON -> ClientProfile.Channel.IN_PERSON
            // Un messaggio senza risposta non si ripete: si cambia strada.
            reading.last?.signal == ClientReading.Signal.NO_ANSWER -> ClientProfile.Channel.PHONE
            reading.heat == ClientReading.Heat.HOT -> ClientProfile.Channel.PHONE
            step == Step.SECOND && reading.last == null -> ClientProfile.Channel.PHONE
            wantsVoice -> ClientProfile.Channel.PHONE
            else -> ClientProfile.Channel.WHATSAPP
        }
        val days = ChronoUnit.DAYS.between(facts.sentOn, today).coerceAtLeast(0)
        val cheaper = facts.cheaperVariant?.takeIf { it.second > 0 }
        val waiting = due.isAfter(today) && reading.last != null
        val headline = when {
            waiting -> if (ChronoUnit.DAYS.between(today, due) <= 4) "Dagli respiro, poi risentilo" else "Aspetta: lo risenti più avanti"
            step == Step.CLOSING -> if (channel == ClientProfile.Channel.WHATSAPP) "Chiudi con gentilezza su WhatsApp" else "Ultima chiamata, senza insistere"
            channel == ClientProfile.Channel.IN_PERSON -> "Proponi di incontrarvi"
            channel == ClientProfile.Channel.PHONE -> if (reading.heat == ClientReading.Heat.HOT) "Chiama oggi: è il momento" else "Chiama oggi, due minuti"
            else -> "Scrivi su WhatsApp oggi"
        }

        val why = buildList {
            add(when (days) { 0L -> "Preventivo inviato oggi."; 1L -> "Preventivo inviato ieri."; else -> "Preventivo inviato $days giorni fa." })
            if (facts.overBudget) add("Il totale (${euro(facts.total)}) supera il budget detto (${p.budget.label}).")
            if (doubt != ClientReading.Doubt.UNKNOWN) add((if (reading.last == null) "Dal profilo il dubbio più probabile è: " else "Adesso: ") +
                doubt.label.replaceFirstChar { it.lowercase() } + ".")
            else if (reading.last == null) add("Non sai ancora che cosa lo frena: usa questo contatto per scoprirlo.")
            when (p.priority) {
                ClientProfile.Priority.TIME -> add("Gli interessano i tempi: dai una data concreta.")
                ClientProfile.Priority.QUALITY -> add("Cerca la qualità: mostra lavori simili.")
                ClientProfile.Priority.TRUST -> add("Deve fidarsi: offri di vedere un lavoro finito.")
                else -> Unit
            }
            when (p.style) {
                ClientProfile.Style.DIRECT -> add("Va al sodo: una frase e una domanda.")
                ClientProfile.Style.PRECISE -> add("Vuole capire tutto: offri di spiegare le voci.")
                ClientProfile.Style.FRIENDLY -> add("Gli piace parlare: meglio la voce.")
                ClientProfile.Style.CAUTIOUS -> add("Ha paura di sbagliare: rassicura con i fatti, senza fretta.")
                else -> Unit
            }
            if (doubt == ClientReading.Doubt.PRICE && cheaper == null) add("Non c'è una variante più economica: non promettere sconti.")
        }.joinToString(" ")

        val tags = listOfNotNull(
            p.priority.takeIf { it != ClientProfile.Priority.UNKNOWN }?.label,
            p.decider.takeIf { it != ClientProfile.Decider.UNKNOWN }?.label,
            p.pace.takeIf { it != ClientProfile.Pace.UNKNOWN }?.label,
            p.style.takeIf { it != ClientProfile.Style.UNKNOWN }?.label,
            channel.label
        )
        val allowed = buildSet {
            add(euro(facts.total))
            cheaper?.let { add(euro(it.second)); add(euro(facts.total - it.second)) }
        }
        return Plan(step, due, channel, headline, why, tags, message(step, facts, variant, doubt, cheaper, today), allowed, reading,
            goal(step, doubt))
    }

    private fun goal(step: Step, doubt: ClientReading.Doubt): String = when {
        step == Step.CLOSING && doubt in setOf(ClientReading.Doubt.SILENCE, ClientReading.Doubt.UNKNOWN) -> "Lasciare la porta aperta"
        else -> when (doubt) {
            ClientReading.Doubt.READY -> "Fissare la data di inizio"
            ClientReading.Doubt.PRICE -> "Capire rispetto a cosa gli sembra alto"
            ClientReading.Doubt.TOGETHER -> "Fissare un momento con chi decide"
            ClientReading.Doubt.COMPARING -> "Guardare insieme le differenze"
            ClientReading.Doubt.WORRY -> "Farsi dire la paura più grande e rispondere"
            ClientReading.Doubt.FUNDS -> "Sapere quando avrà la risposta"
            ClientReading.Doubt.LATER -> "Avere un periodo preciso"
            ClientReading.Doubt.SILENCE -> "Ottenere una risposta, anche un no"
            ClientReading.Doubt.UNKNOWN -> "Scoprire che cosa lo frena"
        }
    }

    /** "Ristrutturazione bagno" -> "la ristrutturazione bagno": si legge come lo direbbe una persona. */
    internal fun workPhrase(title: String): String {
        val clean = title.trim().trimEnd('.')
        if (clean.isEmpty()) return "i lavori"
        val lower = clean.replaceFirstChar { it.lowercase() }
        val first = lower.substringBefore(' ').lowercase()
        if (first in setOf("il", "lo", "la", "i", "gli", "le") || first.startsWith("l'") || first.startsWith("l’")) return lower
        val article = when {
            first in setOf("bagno", "bagnetto", "soggiorno", "salotto", "terrazzo", "balcone", "controsoffitto", "pavimento", "massetto",
                "rifacimento", "ripristino", "cartongesso", "rivestimento", "tetto", "muro", "muretto", "negozio") -> "il "
            first in setOf("smontaggio", "smaltimento", "spostamento", "studio") -> "lo "
            first in setOf("appartamento", "ingresso", "isolamento", "impermeabilizzazione", "ufficio", "intonaco") -> "l'"
            first in setOf("lavori", "pavimenti", "bagni", "controsoffitti", "muri", "ripristini") -> "i "
            first in setOf("piastrelle", "pareti", "facciate", "camere", "demolizioni", "tracce", "opere") -> "le "
            first in setOf("cucina", "camera", "casa", "terrazza", "facciata", "parete", "posa", "pittura", "stanza", "doccia") ||
                first.endsWith("zione") || first.endsWith("tura") -> "la "
            else -> return "«$clean»"
        }
        return article + lower
    }

    private val dateFmt = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)

    /** Un messaggio = un dubbio e una sola domanda. Mai urgenze finte, sconti o date che non ci sono. */
    private fun message(step: Step, f: Facts, variant: Variant, doubt: ClientReading.Doubt,
                        cheaper: Pair<String, Double>?, today: LocalDate): String {
        val name = f.firstName.trim()
        val what = workPhrase(f.estimateTitle)
        val hello = when (variant) {
            Variant.FORMAL -> "Gentile " + f.fullName.trim().ifBlank { "Cliente" } + ","
            else -> if (name.isBlank()) "Buongiorno," else "Buongiorno $name,"
        }
        val sign = if (variant == Variant.FORMAL) "\nCordiali saluti,\nMilan – Edil Milan Stevic" else "\nMilan"
        val start = f.possibleStart?.takeIf { it.isAfter(today) }
        val quiet = doubt in setOf(ClientReading.Doubt.SILENCE, ClientReading.Doubt.UNKNOWN)
        // I saluti valgono se non ha detto niente; se ha detto qualcosa si risponde a quello.
        if (step == Step.CLOSING && (quiet || f.seen.isEmpty())) {
            val valid = f.validUntil
            val offer = when {
                valid == null -> "il preventivo per $what resta valido"
                !valid.isBefore(today) -> "il preventivo per $what resta valido fino al " + valid.format(dateFmt)
                else -> "se vorrà riprendere il preventivo per $what lo aggiorno volentieri"
            }
            return if (variant == Variant.SHORT) "$hello $offer. Io resto a disposizione, quando vuole.$sign"
                else "$hello non voglio disturbarla oltre: $offer. Io resto a disposizione, anche solo per una domanda.$sign"
        }
        val brief = variant == Variant.SHORT || f.profile.style == ClientProfile.Style.DIRECT
        val group = f.profile.decider in setOf(ClientProfile.Decider.COUPLE, ClientProfile.Decider.FAMILY)
        val (body, question) = when (doubt) {
            ClientReading.Doubt.READY ->
                if (start != null) "per $what possiamo iniziare da " + start.format(dateFmt) + "." to "Le va bene se blocco la data per lei?"
                else "per $what guardo il calendario e le propongo una data di inizio precisa." to "C'è un periodo che per lei è più comodo?"
            ClientReading.Doubt.PRICE -> when {
                cheaper != null -> "per $what ho preparato anche la versione «${cheaper.first}»: ${euro(cheaper.second)} in meno." to "Vuole che gliela mandi, così le confronta?"
                else -> "so che per $what l'importo conta. Non chiedo anticipi: si paga man mano, a lavoro fatto e verificato. Se qualcosa non la convince possiamo rivedere insieme le voci." to
                    "Le sembra alto rispetto a quanto aveva previsto o a un altro preventivo?"
            }
            ClientReading.Doubt.TOGETHER ->
                if (f.profile.decider == ClientProfile.Decider.ADMIN) "se per l'assemblea le serve qualche documento in più sul preventivo per $what, glielo preparo." to "Quando ne parlate?"
                else "immagino che del preventivo per $what vogliate parlarne con calma. Se vi è utile passo quando ci siete tutti, così rispondo subito alle domande." to "Quando vi farebbe comodo?"
            ClientReading.Doubt.COMPARING -> "se sta confrontando più preventivi per $what fa bene. Controlli che dentro ci siano le stesse cose: preparazione del fondo, protezioni, smaltimento e finiture." to
                "Vuole che lo guardiamo insieme in dieci minuti?"
            ClientReading.Doubt.WORRY -> "capisco che avere i lavori in casa preoccupi. Le spiego volentieri in che ordine lavoriamo e come proteggiamo gli ambienti, e parla sempre con me." to
                "Qual è la cosa che la preoccupa di più?"
            ClientReading.Doubt.FUNDS -> "per $what non c'è fretta: quando ha la risposta che aspetta ripartiamo da dove eravamo." to "Quando pensa di saperlo, così la risento al momento giusto?"
            ClientReading.Doubt.LATER -> "va benissimo rimandare. Il preventivo per $what lo tengo da parte: se mi dice un periodo, la ricontatto io al momento giusto." to "Quando le piacerebbe farlo?"
            ClientReading.Doubt.SILENCE -> "le scrivo solo per capire se il preventivo per $what le interessa ancora." to "Mi basta un sì, un no o un «più avanti»: va bene tutto."
            ClientReading.Doubt.UNKNOWN -> openQuestion(f, what, group, start)
        }
        // Chi va al sodo legge una frase e una domanda; il resto si dice dopo.
        val shown = if (!brief) body else when (doubt) {
            ClientReading.Doubt.PRICE -> if (cheaper != null) body else "per $what l'importo conta, lo so."
            ClientReading.Doubt.TOGETHER -> if (f.profile.decider == ClientProfile.Decider.ADMIN) body else "se vi è utile passo quando ci siete tutti e parliamo del preventivo per $what."
            ClientReading.Doubt.COMPARING -> "se confronta più preventivi per $what, guardi che dentro ci siano le stesse cose."
            ClientReading.Doubt.WORRY -> "le spiego volentieri come lavoriamo in casa sua per $what."
            else -> body
        }
        val opening = if (!brief && f.profile.style == ClientProfile.Style.FRIENDLY) " spero stia bene." else ""
        val extra = if (brief) "" else when (f.profile.style) {
            ClientProfile.Style.PRECISE -> if (doubt in setOf(ClientReading.Doubt.UNKNOWN, ClientReading.Doubt.PRICE, ClientReading.Doubt.COMPARING))
                " Se vuole le spiego voce per voce che cosa è compreso." else ""
            ClientProfile.Style.CAUTIOUS -> if (doubt == ClientReading.Doubt.UNKNOWN) " Senza impegno, con calma." else ""
            else -> ""
        }
        val first = if (opening.isEmpty()) shown else shown.replaceFirstChar { it.uppercase() }
        return "$hello$opening $first$extra $question$sign"
    }

    /** Non si sa che cosa lo frena: si offre qualcosa di utile e si chiede proprio quello. */
    private fun openQuestion(f: Facts, what: String, group: Boolean, start: LocalDate?): Pair<String, String> {
        val seenIt = if (f.seen.any { it.signal == ClientReading.Signal.ASKS_DETAILS }) "grazie per le domande sul preventivo per $what."
            else if (group) "avete avuto modo di guardare insieme il preventivo per $what?" else "ha avuto modo di guardare il preventivo per $what?"
        return when (f.profile.priority) {
            ClientProfile.Priority.TIME -> (if (start != null) "$seenIt Se ci conferma possiamo iniziare da " + start.format(dateFmt) + "."
                else "$seenIt Se ci conferma le propongo subito una data di inizio.") to "Per quando le servirebbe finito?"
            ClientProfile.Priority.QUALITY -> "$seenIt Ho piacere di mostrarle qualche foto di lavori simili e dei materiali che userei." to "Gliele mando?"
            else -> seenIt to "C'è qualcosa che non la convince: il prezzo, i tempi o come si svolgono i lavori?"
        }
    }

    /**
     * Il testo di Qwen e' accettato solo se non e' vuoto, non e' troppo lungo e
     * non cita importi diversi da quelli dei dati. Altrimenti si usa il modello fisso.
     */
    fun acceptAi(text: String, plan: Plan): Boolean {
        val clean = text.trim()
        if (clean.length !in 20..900) return false
        // Spaces include the non-breaking ones that Italian currency formatting uses.
        val space = Regex("[\\s\u00A0\u202F]")
        val amounts = Regex("""\d{1,3}(?:\.\d{3})*(?:,\d{1,2})?[\s\u00A0\u202F]*€""").findAll(clean)
            .map { it.value.replace(space, "") }.toList()
        val allowed = plan.allowedAmounts.map { it.replace(space, "") }.toSet()
        // "€ 7.900" written the other way round is not allowed at all: too easy to misread.
        if (Regex("€[\\s\u00A0\u202F]*\\d").containsMatchIn(clean)) return false
        // Niente sconti o pressioni che il messaggio di partenza non contiene.
        val pressure = Regex("scont|offerta|promozion|ultim[aoie] (?:post|occasion|disponibil)|solo (?:per )?oggi|affrett|entro (?:oggi|domani)", RegexOption.IGNORE_CASE)
        if (pressure.findAll(clean).any { !plan.message.contains(it.value, ignoreCase = true) }) return false
        return amounts.all { it in allowed }
    }
}
