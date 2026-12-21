package it.edilmilan.ge360.core.common

import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Passo 2 — profilo del cliente. Cinque risposte a un tocco, salvate nella
 * scheda cliente come testo "chiave=valore;…" (niente JSON: si legge anche nei
 * test JVM e resta leggibile nei backup).
 */
data class ClientProfile(
    val decider: Decider = Decider.UNKNOWN,
    val priority: Priority = Priority.UNKNOWN,
    val channel: Channel = Channel.UNKNOWN,
    val pace: Pace = Pace.UNKNOWN,
    val budget: Budget = Budget.UNKNOWN
) {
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
        "pace" to pace.code, "budget" to budget.code).filter { it.second.isNotBlank() }
        .joinToString(";") { "${it.first}=${it.second}" }

    /** "Attenta al prezzo · decide in coppia · ci pensa" */
    fun summary(): String = listOfNotNull(
        when (priority) { Priority.PRICE -> "Attento/a al prezzo"; Priority.TIME -> "Ha fretta"
            Priority.QUALITY -> "Cerca la qualità"; Priority.TRUST -> "Vuole fidarsi"; else -> null },
        when (decider) { Decider.COUPLE -> "decide in coppia"; Decider.FAMILY -> "decide con la famiglia"
            Decider.ADMIN -> "decide l'amministratore"; Decider.ALONE -> "decide da solo/a"; else -> null },
        when (pace) { Pace.FAST -> "decide in fretta"; Pace.THINKS -> "ci pensa"; Pace.SLOW -> "decide con calma"; else -> null }
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }

    companion object {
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
                pick(Budget.values(), "budget", { it.code }, Budget.UNKNOWN)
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
        val possibleStart: LocalDate? = null
    )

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
        val allowedAmounts: Set<String>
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
        return seq.lastOrNull { !it.second.isAfter(today) } ?: seq.first()
    }

    fun euro(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value).replace(",00", "")

    fun plan(facts: Facts, today: LocalDate, variant: Variant = Variant.STANDARD): Plan {
        val (step, due) = currentStep(facts, today)
        val p = facts.profile
        val overBudget = p.budget.max?.let { facts.total > it } == true
        val priceFocus = p.priority == ClientProfile.Priority.PRICE || overBudget
        val channel = when (step) {
            Step.SECOND -> if (p.channel == ClientProfile.Channel.IN_PERSON) ClientProfile.Channel.IN_PERSON else ClientProfile.Channel.PHONE
            else -> if (p.channel == ClientProfile.Channel.UNKNOWN) ClientProfile.Channel.WHATSAPP else p.channel
        }
        val days = ChronoUnit.DAYS.between(facts.sentOn, today).coerceAtLeast(0)
        val together = when (p.decider) {
            ClientProfile.Decider.COUPLE -> "insieme al suo compagno o alla sua compagna"
            ClientProfile.Decider.FAMILY -> "insieme alla famiglia"
            else -> ""
        }
        val cheaper = facts.cheaperVariant?.takeIf { it.second > 0 }
        val start = facts.possibleStart

        val headline = when (channel) {
            ClientProfile.Channel.PHONE -> "Chiamala oggi, due minuti"
            ClientProfile.Channel.IN_PERSON -> "Proponi di passare a trovarla"
            else -> when (step) {
                Step.CLOSING -> "Chiudi con gentilezza su WhatsApp"
                else -> "Scrivile su WhatsApp oggi"
            }
        }.let { if (facts.profile.decider == ClientProfile.Decider.ADMIN) it.replace("Chiamala", "Chiama").replace("Scrivile", "Scrivi").replace("passare a trovarla", "un incontro") else it }

        val why = buildList {
            add("Preventivo inviato $days giorni fa.")
            when {
                overBudget -> add("Il totale (${euro(facts.total)}) supera il budget detto (${p.budget.label}).")
                p.priority == ClientProfile.Priority.PRICE -> add("Guarda soprattutto il prezzo.")
                p.priority == ClientProfile.Priority.TIME -> add("Le interessano i tempi: dai una data concreta.")
                p.priority == ClientProfile.Priority.QUALITY -> add("Cerca la qualità: mostra lavori simili.")
                p.priority == ClientProfile.Priority.TRUST -> add("Deve fidarsi: offri di vedere un lavoro finito.")
            }
            if (together.isNotBlank()) add("Decide $together: proponi di vederlo insieme.")
            if (p.decider == ClientProfile.Decider.ADMIN) add("Decide l'amministratore: offri i documenti per l'assemblea.")
            if (priceFocus && cheaper == null) add("Non c'è una variante più economica: non promettere sconti, offri di rivedere le voci.")
        }.joinToString(" ")

        val tags = listOfNotNull(
            p.priority.takeIf { it != ClientProfile.Priority.UNKNOWN }?.label,
            p.decider.takeIf { it != ClientProfile.Decider.UNKNOWN }?.label,
            p.pace.takeIf { it != ClientProfile.Pace.UNKNOWN }?.label,
            channel.label
        )

        val message = message(step, facts, variant, priceFocus, cheaper, start, together)
        val allowed = buildSet {
            add(euro(facts.total))
            cheaper?.let { add(euro(it.second)); add(euro(facts.total - it.second)) }
        }
        return Plan(step, due, channel, headline, why, tags, message, allowed)
    }

    private fun message(step: Step, f: Facts, variant: Variant, priceFocus: Boolean,
                        cheaper: Pair<String, Double>?, start: LocalDate?, together: String): String {
        val name = f.firstName.trim()
        val what = f.estimateTitle.trim().ifBlank { "i lavori" }.replaceFirstChar { it.lowercase() }
        val hello = when (variant) {
            Variant.FORMAL -> "Gentile " + f.fullName.trim().ifBlank { "Cliente" } + ","
            else -> if (name.isBlank()) "Buongiorno," else "Buongiorno $name,"
        }
        val sign = if (variant == Variant.FORMAL) "\nCordiali saluti,\nMilan – Edil Milan Stevic" else "\nMilan"
        val dateFmt = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
        if (variant == Variant.SHORT) {
            return when (step) {
                Step.CLOSING -> "$hello resto a disposizione per il preventivo di $what, quando vuole.$sign"
                else -> "$hello ha avuto modo di guardare il preventivo di $what? Mi dica pure se ha domande.$sign"
            }
        }
        val core = when (step) {
            Step.FIRST, Step.SECOND -> buildString {
                append(if (together.isNotBlank()) " ha avuto modo di guardare il preventivo di $what $together?"
                    else " ha avuto modo di guardare il preventivo di $what?")
                when {
                    priceFocus && cheaper != null ->
                        append(" Se vuole contenere la spesa ho preparato anche la versione «${cheaper.first}»: ${euro(cheaper.second)} in meno.")
                    priceFocus -> append(" Se il totale è più alto di quanto pensava, possiamo rivedere insieme le voci e trovare la soluzione giusta.")
                    f.profile.priority == ClientProfile.Priority.TIME && start != null ->
                        append(" Se ci conferma, possiamo iniziare da " + start.format(dateFmt) + ".")
                    f.profile.priority == ClientProfile.Priority.TIME -> append(" Se ci conferma, le propongo subito una data di inizio.")
                    f.profile.priority == ClientProfile.Priority.QUALITY -> append(" Se le fa piacere le mando qualche foto di lavori simili e dei materiali che userei.")
                    f.profile.priority == ClientProfile.Priority.TRUST -> append(" Se vuole, possiamo vedere insieme un lavoro simile appena finito.")
                    else -> append(" Sono a disposizione per qualsiasi domanda o modifica.")
                }
                append(if (step == Step.SECOND) " Quando le farebbe comodo sentirci due minuti?" else
                    if (together.isNotBlank()) " Quando vi farebbe comodo vederlo insieme?" else "")
            }
            Step.CLOSING -> " non voglio disturbarla oltre: il preventivo di $what resta valido e io resto a disposizione se in futuro volesse riprenderlo."
        }
        return hello + core + sign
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
        return amounts.all { it in allowed }
    }
}
