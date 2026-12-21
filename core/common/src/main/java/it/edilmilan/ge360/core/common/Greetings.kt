package it.edilmilan.ge360.core.common

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Passo 6 — auguri ai clienti, per sempre.
 *
 * Tre oggetti puri (niente Android, testati in JVM):
 * - [GreetingCalendar]: quali ricorrenze cadono in un giorno, Pasqua, compleanni;
 * - [GreetingAudience]: chi riceve gli auguri e chi no;
 * - [GreetingMessage]: modelli, segnaposto, tono e controllo dei testi di Qwen.
 *
 * L'app prepara lista e messaggi; ogni invio parte da un tocco di Milan in
 * WhatsApp. Qui non c'e' nessun invio.
 */

/** Come sono costruiti i messaggi di una ricorrenza: decide quale modello usare. */
enum class GreetingKind(val templateKey: String) {
    CHRISTMAS("natale"), NEW_YEAR("capodanno"), EASTER("pasqua"),
    BIRTHDAY("compleanno"), JOB_ANNIVERSARY("anniversario"), CUSTOM("festa")
}

/**
 * Una ricorrenza in un giorno preciso. [key] + anno identificano l'invio: un
 * cliente riceve un solo messaggio per [key] all'anno.
 */
data class GreetingOccasion(val key: String, val label: String, val kind: GreetingKind, val date: LocalDate) {
    val year: Int get() = date.year
    /** Natale e Capodanno si possono rimandare (vedi [GreetingCalendar.canPostpone]). */
    val postponable: Boolean get() = kind == GreetingKind.CHRISTMAS || kind == GreetingKind.NEW_YEAR
}

/** Data fissa ogni anno (Natale, Capodanno, Ferragosto…). [key] non cambia mai. */
data class GreetingFixedDay(
    val key: String,
    val label: String,
    val month: Int,
    val day: Int,
    val enabled: Boolean = true,
    val builtIn: Boolean = false
) {
    val kind: GreetingKind get() = when (key) {
        GreetingCalendar.CHRISTMAS -> GreetingKind.CHRISTMAS
        GreetingCalendar.NEW_YEAR -> GreetingKind.NEW_YEAR
        else -> GreetingKind.CUSTOM
    }
}

/** Impostazioni degli auguri (salvate da GreetingSettingsStore, finiscono nel backup Clienti). */
data class GreetingSettings(
    val fixedDays: List<GreetingFixedDay> = GreetingCalendar.DEFAULT_FIXED_DAYS,
    val easter: Boolean = true,
    val birthdays: Boolean = true,
    /** "È passato un anno dal bagno, tutto bene?": spento per default. */
    val anniversaries: Boolean = false,
    val hour: Int = 9,
    val minute: Int = 0,
    /** Anche chi ha ricevuto un preventivo, non solo i clienti acquisiti. */
    val includeEstimateOnly: Boolean = false,
    /** Anche clienti con temperatura Freddo o ultima impressione Teso. */
    val includeColdOrTense: Boolean = false,
    val signature: String = GreetingMessage.DEFAULT_SIGNATURE
) {
    /** "natale|Natale|12-24|1|1;…": testo semplice, si legge nei test JVM e nei backup. */
    fun encodeFixedDays(): String = fixedDays.joinToString(";") { d ->
        listOf(d.key, d.label.replace('|', ' ').replace(';', ' '), "%02d-%02d".format(d.month, d.day),
            if (d.enabled) "1" else "0", if (d.builtIn) "1" else "0").joinToString("|")
    }

    companion object {
        /** Le date fisse predefinite restano sempre in elenco (si possono solo spegnere). */
        fun decodeFixedDays(value: String): List<GreetingFixedDay> {
            val parsed = value.split(';').mapNotNull { row ->
                val p = row.split('|')
                if (p.size < 4) return@mapNotNull null
                val md = p[2].split('-').mapNotNull { it.toIntOrNull() }
                if (md.size != 2 || !GreetingCalendar.validDay(md[0], md[1]) || p[0].isBlank() || p[1].isBlank()) return@mapNotNull null
                GreetingFixedDay(p[0], p[1], md[0], md[1], p[3] == "1",
                    p[0] == GreetingCalendar.CHRISTMAS || p[0] == GreetingCalendar.NEW_YEAR)
            }.distinctBy { it.key }
            val builtIns = GreetingCalendar.DEFAULT_FIXED_DAYS.map { def -> parsed.firstOrNull { it.key == def.key }?.copy(
                label = def.label, month = def.month, day = def.day, builtIn = true) ?: def }
            return builtIns + parsed.filter { p -> builtIns.none { it.key == p.key } }
        }
    }
}

/** Compleanno letto dal campo libero della scheda cliente. [year] e' facoltativo. */
data class GreetingBirthday(val month: Int, val day: Int, val year: Int? = null) {
    fun label(): String = "%02d/%02d".format(day, month) + (year?.let { "/$it" } ?: "")
}

object GreetingCalendar {
    const val CHRISTMAS = "natale"
    const val NEW_YEAR = "capodanno"
    const val EASTER = "pasqua"
    const val BIRTHDAY = "compleanno"
    const val ANNIVERSARY = "anniversario"
    /** Giorni entro cui Natale e Capodanno si possono ancora rimandare. */
    const val POSTPONE_DAYS = 3L

    val DEFAULT_FIXED_DAYS = listOf(
        GreetingFixedDay(CHRISTMAS, "Natale", 12, 24, enabled = true, builtIn = true),
        GreetingFixedDay(NEW_YEAR, "Capodanno", 12, 31, enabled = true, builtIn = true)
    )

    /**
     * Domenica di Pasqua (computus gregoriano, algoritmo anonimo di Meeus/Jones/Butcher).
     * Gli auguri partono la mattina della domenica.
     */
    fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(year, month, day)
    }

    /** Giorno e mese esistono in almeno un anno (il 29/02 si'). */
    fun validDay(month: Int, day: Int): Boolean =
        month in 1..12 && day in 1..java.time.Month.of(month).maxLength()

    private val MONTHS = listOf("gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic")

    /**
     * Legge GG/MM, GG/MM/AAAA, GG-MM-AA, G.M, AAAA-MM-GG e "12 marzo 1980".
     * Null se non si capisce: in quel caso il compleanno viene ignorato e la
     * scheda cliente mostra "data non riconosciuta".
     */
    fun parseBirthday(text: String): GreetingBirthday? {
        val clean = text.trim().lowercase(Locale.ITALIAN)
        if (clean.isEmpty()) return null
        Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})$""").matchEntire(clean)?.let { m ->
            val (y, mo, d) = m.destructured
            return build(d.toInt(), mo.toInt(), y.toInt())
        }
        Regex("""^(\d{1,2})\s*[-/.]\s*(\d{1,2})(?:\s*[-/.]\s*(\d{2}|\d{4}))?$""").matchEntire(clean)?.let { m ->
            val (d, mo, y) = m.destructured
            return build(d.toInt(), mo.toInt(), year(y))
        }
        Regex("""^(\d{1,2})\s+([a-zà]+)\.?(?:\s+(\d{2}|\d{4}))?$""").matchEntire(clean)?.let { m ->
            val (d, name, y) = m.destructured
            val month = MONTHS.indexOfFirst { name.startsWith(it) } + 1
            if (month == 0 || name.length < 3) return null
            return build(d.toInt(), month, year(y))
        }
        return null
    }

    private fun year(text: String): Int? = when (text.length) {
        4 -> text.toInt()
        // "80" → 1980, "05" → 2005: nessun cliente e' nato nel futuro.
        2 -> text.toInt().let { if (it <= LocalDate.now().year % 100) 2000 + it else 1900 + it }
        else -> null
    }

    private fun build(day: Int, month: Int, year: Int?): GreetingBirthday? {
        if (!validDay(month, day)) return null
        if (year != null) {
            if (year !in 1900..LocalDate.now().year) return null
            if (runCatching { LocalDate.of(year, month, day) }.isFailure) return null
        }
        return GreetingBirthday(month, day, year)
    }

    /** Il compleanno in quell'anno. Il 29/02 negli anni non bisestili si festeggia il 28/02. */
    fun birthdayIn(birthday: GreetingBirthday, year: Int): LocalDate =
        MonthDay.of(birthday.month, birthday.day).atYear(year)

    /** Giorni al prossimo compleanno (0 = oggi). */
    fun daysToBirthday(birthday: GreetingBirthday, today: LocalDate): Long {
        val thisYear = birthdayIn(birthday, today.year)
        val next = if (thisYear.isBefore(today)) birthdayIn(birthday, today.year + 1) else thisYear
        return ChronoUnit.DAYS.between(today, next)
    }

    /** Le ricorrenze uguali per tutti (date fisse e Pasqua) che cadono in [date]. */
    fun commonOccasions(date: LocalDate, settings: GreetingSettings): List<GreetingOccasion> = buildList {
        settings.fixedDays.filter { it.enabled }.forEach { day ->
            if (MonthDay.of(day.month, day.day).atYear(date.year) == date &&
                // Un 29/02 fisso non si sposta al 28: cade solo negli anni bisestili.
                (day.month != 2 || day.day != 29 || date.isLeapYear))
                add(GreetingOccasion(day.key, day.label, day.kind, date))
        }
        if (settings.easter && easterSunday(date.year) == date)
            add(GreetingOccasion(EASTER, "Pasqua", GreetingKind.EASTER, date))
    }

    /** Il compleanno del cliente, se cade in [date] e i compleanni sono attivi. */
    fun birthdayOccasion(date: LocalDate, birthdayText: String, settings: GreetingSettings): GreetingOccasion? {
        if (!settings.birthdays) return null
        val birthday = parseBirthday(birthdayText) ?: return null
        return if (birthdayIn(birthday, date.year) == date) GreetingOccasion(BIRTHDAY, "Compleanno", GreetingKind.BIRTHDAY, date) else null
    }

    /** Un anno (o 2, 3…) esatto dalla chiusura del cantiere, se attivo. */
    fun anniversaryOccasion(date: LocalDate, closedOn: LocalDate?, settings: GreetingSettings): GreetingOccasion? {
        if (!settings.anniversaries || closedOn == null) return null
        val years = ChronoUnit.YEARS.between(closedOn, date)
        return if (years >= 1 && closedOn.plusYears(years) == date)
            GreetingOccasion(ANNIVERSARY, "Anniversario del lavoro", GreetingKind.JOB_ANNIVERSARY, date) else null
    }

    /**
     * Ricorrenze ancora in lista oggi perche' Milan le ha rimandate.
     * [carried]: chiave "natale:2026" → ultimo giorno in cui restano in lista.
     */
    fun carriedOccasions(today: LocalDate, settings: GreetingSettings, carried: Map<String, LocalDate>): List<GreetingOccasion> =
        carried.mapNotNull { (id, until) ->
            val key = id.substringBefore(':')
            val year = id.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
            val day = settings.fixedDays.firstOrNull { it.key == key && it.enabled } ?: return@mapNotNull null
            val original = MonthDay.of(day.month, day.day).atYear(year)
            val occasion = GreetingOccasion(day.key, day.label, day.kind, original)
            occasion.takeIf { it.postponable && today.isAfter(original) && !today.isAfter(until) &&
                !today.isAfter(original.plusDays(POSTPONE_DAYS)) }
        }

    fun carryKey(occasion: GreetingOccasion): String = occasion.key + ":" + occasion.year

    /** "Rimanda a domani": solo Natale e Capodanno, finche' domani e' entro 3 giorni dalla data. */
    fun canPostpone(occasion: GreetingOccasion, today: LocalDate): Boolean =
        occasion.postponable && !today.plusDays(1).isAfter(occasion.date.plusDays(POSTPONE_DAYS))

    /**
     * Prossima sveglia all'ora scelta, ora di Roma. ZonedDateTime gestisce il cambio
     * dell'ora legale: un'ora che non esiste (es. 2:30 di fine marzo) slitta in avanti.
     */
    fun nextAlarm(now: ZonedDateTime, hour: Int, minute: Int, zone: ZoneId = ROME): ZonedDateTime {
        val local = now.withZoneSameInstant(zone)
        val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        var next = local.toLocalDate().atTime(time).atZone(zone)
        if (!next.isAfter(local)) next = local.toLocalDate().plusDays(1).atTime(time).atZone(zone)
        return next
    }

    fun mondayOf(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)

    val ROME: ZoneId = ZoneId.of("Europe/Rome")
}

/** Quello che serve sapere di un cliente per decidere se riceve gli auguri. */
data class GreetingCandidate(
    val clientGe360Id: String,
    val firstName: String,
    val fullName: String,
    /** Numero per wa.me, gia' normalizzato; vuoto se non valido. */
    val whatsapp: String,
    val greetingsEnabled: Boolean,
    val temperature: String,
    /** Ultima impressione registrata (auguri esclusi), null se nessuna. */
    val lastSignal: String?,
    /** Almeno un cantiere chiuso o un preventivo accettato (o fase "Cliente acquisito"). */
    val acquired: Boolean,
    /** Ha ricevuto almeno un preventivo. */
    val receivedEstimate: Boolean,
    val birthday: String = "",
    val closedOn: LocalDate? = null
)

/** Invio gia' registrato (inviato o saltato): la riga sparisce dalla lista. */
data class GreetingSentKey(val clientGe360Id: String, val occasionKey: String, val year: Int)

object GreetingAudience {
    const val COLD = "Freddo"
    const val TENSE = "Teso"

    /** Perche' un cliente non riceve gli auguri; null = li riceve. */
    fun exclusion(c: GreetingCandidate, settings: GreetingSettings): String? = when {
        !c.greetingsEnabled -> "Auguri spenti nella scheda"
        c.firstName.isBlank() && c.fullName.isBlank() -> "Nome mancante"
        c.whatsapp.isBlank() -> "Numero di telefono non valido"
        !c.acquired && !(settings.includeEstimateOnly && c.receivedEstimate) ->
            if (c.receivedEstimate) "Solo preventivo (non incluso)" else "Non ancora cliente"
        !settings.includeColdOrTense && c.temperature == COLD -> "Cliente freddo"
        !settings.includeColdOrTense && c.lastSignal == TENSE -> "Ultima impressione tesa"
        else -> null
    }

    fun eligible(c: GreetingCandidate, settings: GreetingSettings): Boolean = exclusion(c, settings) == null

    /** Una riga della lista: cliente + ricorrenza. */
    data class Due(val candidate: GreetingCandidate, val occasion: GreetingOccasion)

    /**
     * Chi salutare in [date]: ricorrenze comuni (piu' quelle rimandate) per tutti,
     * compleanno e anniversario per chi li ha. Un solo messaggio per ricorrenza
     * all'anno: chi e' in [done] non compare piu'.
     */
    fun due(
        candidates: List<GreetingCandidate>,
        date: LocalDate,
        settings: GreetingSettings,
        done: Set<GreetingSentKey>,
        carried: Map<String, LocalDate> = emptyMap()
    ): List<Due> {
        val common = (GreetingCalendar.commonOccasions(date, settings) +
            GreetingCalendar.carriedOccasions(date, settings, carried)).distinctBy { it.key to it.year }
        return candidates.filter { eligible(it, settings) }.flatMap { c ->
            val own = listOfNotNull(
                GreetingCalendar.birthdayOccasion(date, c.birthday, settings),
                GreetingCalendar.anniversaryOccasion(date, c.closedOn, settings)
            )
            (common + own).map { Due(c, it) }
        }.filter { GreetingSentKey(it.candidate.clientGe360Id, it.occasion.key, it.occasion.year) !in done }
            .distinctBy { Triple(it.candidate.clientGe360Id, it.occasion.key, it.occasion.year) }
    }

    /**
     * Anteprima del lunedi': "Questa settimana: 2 compleanni, Natale (14)".
     * [byDay] sono le righe di ciascun giorno della settimana; vuoto = niente riga.
     */
    fun weekPreview(byDay: List<List<Due>>): String {
        val all = byDay.flatten()
        if (all.isEmpty()) return ""
        val birthdays = all.count { it.occasion.kind == GreetingKind.BIRTHDAY }
        val anniversaries = all.count { it.occasion.kind == GreetingKind.JOB_ANNIVERSARY }
        val parts = buildList {
            if (birthdays > 0) add(if (birthdays == 1) "1 compleanno" else "$birthdays compleanni")
            if (anniversaries > 0) add(if (anniversaries == 1) "1 anniversario" else "$anniversaries anniversari")
            all.filter { it.occasion.kind != GreetingKind.BIRTHDAY && it.occasion.kind != GreetingKind.JOB_ANNIVERSARY }
                .groupBy { it.occasion.label }.forEach { (label, rows) -> add("$label (${rows.size})") }
        }
        return "Questa settimana: " + parts.joinToString(", ")
    }

    /** Titolo della notifica: "Natale: 14 clienti da salutare". */
    fun notificationTitle(rows: List<Due>): String {
        val labels = rows.map { it.occasion.label }.distinct()
        val people = rows.map { it.candidate.clientGe360Id }.distinct().size
        val who = if (people == 1) "1 cliente da salutare" else "$people clienti da salutare"
        return when {
            labels.size == 1 && rows.first().occasion.kind == GreetingKind.BIRTHDAY ->
                if (people == 1) "Compleanno di ${rows.first().candidate.fullName}" else "Compleanni: $who"
            labels.size == 1 -> labels.first() + ": " + who
            else -> "Auguri: $who"
        }
    }
}

object GreetingMessage {
    const val DEFAULT_SIGNATURE = "Milan – Edil Milan Stevic"
    const val CATEGORY = "Auguri"

    enum class Tone(val label: String) { FORMAL("Formale"), CORDIAL("Cordiale"), FRIENDLY("Amichevole") }

    /** Segnaposto ammessi nei modelli. */
    val PLACEHOLDERS = listOf("{nome}", "{nome_completo}", "{lavoro}", "{anni_cliente}", "{ricorrenza}", "{firma}")

    /**
     * Tono automatico: caldo → Amichevole; nuovo, freddo, dormiente o con
     * amministratore → Formale; tutti gli altri → Cordiale. Milan lo cambia con un tocco.
     */
    fun autoTone(temperature: String, profile: ClientProfile, acquired: Boolean): Tone = when {
        temperature == "Freddo" || temperature == "Dormiente" -> Tone.FORMAL
        !acquired -> Tone.FORMAL
        profile.decider == ClientProfile.Decider.ADMIN -> Tone.FORMAL
        temperature == "Caldo" -> Tone.FRIENDLY
        else -> Tone.CORDIAL
    }

    fun toneFor(label: String): Tone = Tone.values().firstOrNull { it.label.equals(label, true) } ?: Tone.CORDIAL

    /** Titolo del modello in Messaggi: "Auguri · Natale · Formale". */
    fun templateTitle(kind: GreetingKind, tone: Tone): String = "Auguri · " + kindLabel(kind) + " · " + tone.label

    fun kindLabel(kind: GreetingKind): String = when (kind) {
        GreetingKind.CHRISTMAS -> "Natale"
        GreetingKind.NEW_YEAR -> "Capodanno"
        GreetingKind.EASTER -> "Pasqua"
        GreetingKind.BIRTHDAY -> "Compleanno"
        GreetingKind.JOB_ANNIVERSARY -> "Anniversario del lavoro"
        GreetingKind.CUSTOM -> "Altra festa"
    }

    /** Modelli fissi: 2-3 righe, un'emoji al massimo, niente prezzi. */
    fun defaultTemplate(kind: GreetingKind, tone: Tone): String = when (kind) {
        GreetingKind.CHRISTMAS -> when (tone) {
            Tone.FORMAL -> "Gentile {nome_completo}, le porgo i migliori auguri di buon Natale e di un sereno anno nuovo.\n{firma}"
            Tone.CORDIAL -> "Buongiorno {nome}, le auguro un sereno Natale. Spero che {lavoro} le stia dando soddisfazione.\n{firma}"
            Tone.FRIENDLY -> "Ciao {nome}, buon Natale a te e alla tua famiglia! Spero che {lavoro} vi stia dando tante soddisfazioni.\n{firma}"
        }
        GreetingKind.NEW_YEAR -> when (tone) {
            Tone.FORMAL -> "Gentile {nome_completo}, le auguro un felice anno nuovo, sereno e in salute.\n{firma}"
            Tone.CORDIAL -> "Buongiorno {nome}, le auguro un buon anno! Grazie per la fiducia di questi {anni_cliente}.\n{firma}"
            Tone.FRIENDLY -> "Ciao {nome}, buon anno a te e ai tuoi! Che il nuovo anno porti serenità.\n{firma}"
        }
        GreetingKind.EASTER -> when (tone) {
            Tone.FORMAL -> "Gentile {nome_completo}, le porgo i migliori auguri di buona Pasqua.\n{firma}"
            Tone.CORDIAL -> "Buongiorno {nome}, le auguro una serena Pasqua.\n{firma}"
            Tone.FRIENDLY -> "Ciao {nome}, buona Pasqua a te e alla tua famiglia!\n{firma}"
        }
        GreetingKind.BIRTHDAY -> when (tone) {
            Tone.FORMAL -> "Gentile {nome_completo}, le porgo i migliori auguri di buon compleanno.\n{firma}"
            Tone.CORDIAL -> "Buongiorno {nome}, tanti auguri di buon compleanno!\n{firma}"
            Tone.FRIENDLY -> "Ciao {nome}, tanti auguri di buon compleanno! 🎂 Passa una bella giornata.\n{firma}"
        }
        GreetingKind.JOB_ANNIVERSARY -> when (tone) {
            Tone.FORMAL -> "Gentile {nome_completo}, è passato un anno da quando abbiamo finito {lavoro}. Spero sia tutto in ordine: resto a disposizione.\n{firma}"
            Tone.CORDIAL -> "Buongiorno {nome}, è passato un anno da quando abbiamo finito {lavoro}: tutto bene? Se serve qualcosa, mi scriva pure.\n{firma}"
            Tone.FRIENDLY -> "Ciao {nome}, è già passato un anno da quando abbiamo finito {lavoro}: tutto bene? Per qualsiasi cosa scrivimi.\n{firma}"
        }
        GreetingKind.CUSTOM -> when (tone) {
            Tone.FORMAL -> "Gentile {nome_completo}, le porgo i migliori auguri per {ricorrenza}.\n{firma}"
            Tone.CORDIAL -> "Buongiorno {nome}, tanti auguri per {ricorrenza}!\n{firma}"
            Tone.FRIENDLY -> "Ciao {nome}, auguri di {ricorrenza} a te e alla tua famiglia!\n{firma}"
        }
    }

    /** I fatti del messaggio. Null o vuoto = dato mancante: la frase che lo usa sparisce. */
    data class Facts(
        val firstName: String,
        val fullName: String,
        /** Titolo dell'ultimo cantiere come lo scrive Milan ("Bagno via Rossetti 12"). */
        val jobTitle: String?,
        /** Indirizzo del cantiere, usato solo se il titolo non dice gia' dove. */
        val jobAddress: String?,
        /** Anni da cliente (sotto i 2 la frase che li cita viene tolta). */
        val years: Int,
        val occasionLabel: String,
        val signature: String = DEFAULT_SIGNATURE
    )

    private val ARTICLES = mapOf(
        "bagno" to "il", "bagni" to "i", "pavimento" to "il", "pavimenti" to "i", "controsoffitto" to "il",
        "cartongesso" to "il", "soggiorno" to "il", "salotto" to "il", "rivestimento" to "il", "rifacimento" to "il",
        "lavoro" to "il", "lavori" to "i", "tetto" to "il", "box" to "il", "corridoio" to "il", "balcone" to "il",
        "parquet" to "il", "muro" to "il", "muri" to "i", "massetto" to "il", "decorativo" to "il", "marmorino" to "il",
        "cucina" to "la", "camera" to "la", "cameretta" to "la", "casa" to "la", "facciata" to "la", "doccia" to "la",
        "pittura" to "la", "tinteggiatura" to "la", "ristrutturazione" to "la", "scala" to "la", "terrazza" to "la",
        "mansarda" to "la", "cantina" to "la", "taverna" to "la", "parete" to "la", "pareti" to "le",
        "stanza" to "la", "stanze" to "le", "finitura" to "la", "finiture" to "le", "piastrellatura" to "la",
        "appartamento" to "l'", "impianto" to "l'", "intervento" to "l'", "ingresso" to "l'", "ufficio" to "l'",
        "infissi" to "gli", "interni" to "gli", "esterni" to "gli"
    )
    private val STREET = Regex("""\b(via|viale|piazza|piazzale|corso|strada|largo|vicolo|salita|riva|androna)\b""", RegexOption.IGNORE_CASE)

    /**
     * "Bagno via Rossetti 12" → "il bagno in via Rossetti 12".
     * Null quando l'articolo non e' sicuro: meglio togliere la frase che sbagliare l'italiano.
     */
    fun jobPhrase(title: String?, address: String?): String? {
        val raw = title?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        if (raw.isBlank()) return null
        val words = raw.split(' ')
        val first = words.first().lowercase(Locale.ITALIAN)
        val article = ARTICLES[first] ?: return null
        var rest = words.drop(1).joinToString(" ")
        val street = STREET.find(rest)
        if (street != null) {
            val before = rest.substring(0, street.range.first).trim()
            val after = rest.substring(street.range.first).replaceFirstChar { it.lowercase() }
            val prep = before.substringAfterLast(' ').lowercase(Locale.ITALIAN)
            rest = listOf(before, if (prep in setOf("in", "di", "a", "da")) "" else "in", after)
                .filter { it.isNotBlank() }.joinToString(" ")
        } else {
            val street2 = address?.substringBefore(',')?.trim().orEmpty()
            if (STREET.find(street2)?.range?.first == 0) rest = (if (rest.isBlank()) "" else "$rest ") + "in " +
                street2.replaceFirstChar { it.lowercase() }
        }
        val noun = (first + if (rest.isBlank()) "" else " $rest").trim()
        return if (article.endsWith("'")) article + noun else "$article $noun"
    }

    /**
     * Solo il tipo di lavoro, senza indirizzo ("il bagno"): e' quello che puo'
     * andare a Qwen. Null se l'articolo non e' sicuro.
     */
    fun jobKind(title: String?): String? {
        val first = title?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.lowercase(Locale.ITALIAN).orEmpty()
        val article = ARTICLES[first] ?: return null
        return if (article.endsWith("'")) article + first else "$article $first"
    }

    /** Valori dei segnaposto; null = mancante. */
    fun values(f: Facts): Map<String, String?> {
        return mapOf(
            "nome" to f.firstName.trim().ifBlank { f.fullName.trim() }.ifBlank { null },
            "nome_completo" to f.fullName.trim().ifBlank { f.firstName.trim() }.ifBlank { null },
            "lavoro" to jobPhrase(f.jobTitle, f.jobAddress),
            // "Grazie per la fiducia di questi 3 anni": sotto i 2 anni la frase sparisce.
            "anni_cliente" to if (f.years >= 2) "${f.years} anni" else null,
            "ricorrenza" to f.occasionLabel.trim().ifBlank { null },
            "firma" to f.signature.trim().ifBlank { DEFAULT_SIGNATURE }
        )
    }

    private val PLACEHOLDER = Regex("""\{([a-z_]+)\}""")
    private val SENTENCE_END = Regex("""(?<=[.!?])\s+""")

    /**
     * Sostituisce i segnaposto. Una frase con un dato mancante (o un segnaposto
     * sconosciuto) viene tolta per intero: mai "il {lavoro}" o buchi nel testo.
     * Null se non resta niente oltre alla firma.
     */
    fun render(template: String, values: Map<String, String?>): String? {
        val lines = template.replace("\r", "").split('\n').map { line ->
            line.split(SENTENCE_END).filter { sentence ->
                PLACEHOLDER.findAll(sentence).all { !values[it.groupValues[1]].isNullOrBlank() }
            }.joinToString(" ") { sentence ->
                PLACEHOLDER.replace(sentence) { values[it.groupValues[1]].orEmpty().trim() }
            }.replace(Regex(" {2,}"), " ").trim()
        }.filter { it.isNotBlank() }
        val signature = values["firma"].orEmpty().trim()
        if (lines.none { it != signature }) return null
        return lines.joinToString("\n")
    }

    /** Messaggio pronto: modello (di Milan o fisso), dati del cliente, firma. */
    fun build(template: String, facts: Facts): String? = render(template, values(facts))

    // ------------------------------------------------------------------
    // Qwen
    // ------------------------------------------------------------------

    private val FORBIDDEN = listOf("€", "euro", "scont", "offert", "promo", "prezz", "gratis", "omaggio", "coupon",
        "codice", "preventiv", "occasione", "%", "http", "www.", "saldi", "risparmi", "costo", "tariff")

    /** Perche' un testo di Qwen viene scartato; null = accettato. */
    fun rejectAi(text: String): String? {
        val clean = text.trim()
        val lower = clean.lowercase(Locale.ITALIAN)
        return when {
            clean.length < 15 -> "testo troppo corto"
            clean.length > 420 -> "testo troppo lungo"
            clean.lines().count { it.isNotBlank() } > 4 -> "più di 3 righe"
            Regex("""\d[\d.,\s]*(€|eur)""", RegexOption.IGNORE_CASE).containsMatchIn(clean) -> "contiene un importo"
            Regex("""\d{6,}""").containsMatchIn(clean.replace(" ", "")) -> "contiene un numero di telefono"
            FORBIDDEN.any { lower.contains(it) } -> "parla di prezzi, sconti o offerte"
            emojiCount(clean) > 2 -> "troppe emoji"
            else -> null
        }
    }

    fun acceptAi(text: String): Boolean = rejectAi(text) == null

    private fun emojiCount(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp >= 0x1F300 || cp in 0x2600..0x27BF) count++
            i += Character.charCount(cp)
        }
        return count
    }
}
