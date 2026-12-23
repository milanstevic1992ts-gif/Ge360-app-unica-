package it.edilmilan.ge360

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Le domande a voce a cui il telefono risponde da solo, con regole fisse: niente modello, niente attesa.
 * Nel dubbio [question] dà null e la frase va a Jarvis sul server. Senza Android, con test.
 */
internal object TalkAnswers {
    enum class Question { TODAY, TOMORROW, DEADLINES, CLIENTS }

    private val lead = Regex("^(?:(?:ok|ehi|hey|jarvis|allora|senti|e|ma|oggi|domani)\\s+)*" +
        "(?:cosa|cos'|che|chi|qual[ei]|quando|dove|dimmi|mostrami|mostra|leggimi|leggi|fammi|elenca|programma|piano|impegni|scadenze|clienti|ci sono|abbiamo|ho)\\b")
    private val writes = Regex("\\b(?:ricorda\\w*|promemoria|aggiungi|segna\\w*|crea|registra|salva|annota|appunta|sposta|cancella|elimina|modifica|prepara|manda|scrivi|compra\\w*|porta\\w*)\\b")
    private val explains = Regex("cos'è|cosa è|\\bsignifica\\b|\\bcome (?:si|funziona)\\b|\\bserve\\b")
    private val money = Regex("\\b(?:spes[oaei]|incass\\w*|guadagn\\w*|cost\\w*|euro|fattur\\w*|preventiv\\w*|pagat\\w*|pagare)\\b")
    private val past = Regex("\\b(?:fatto|lavorato|finito|andat[oi])\\b")
    private val deadlines = Regex("\\b(?:scadenz[ae]|scad(?:e|ono)|durc|f24)\\b")
    private val day = Regex("\\b(?:fare|faccio|facciamo|programma|piano|lavor[io]|attività|impegn[io]|appuntament[io]|cantier[ei]|giornata|andare|vado|andiamo|agenda)\\b")
    private val clients = Regex("\\bclient[ei]\\b.*\\b(?:seguire|(?:ri)?chiamare|(?:ri)?sentire|attenzione)\\b|^(?:jarvis )?chi devo (?:(?:ri)?chiamare|(?:ri)?sentire|seguire)\\b")

    fun question(spoken: String): Question? {
        val text = spoken.trim().lowercase(Locale.ITALIAN).replace('’', '\'').replace(Regex("[?!.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (!lead.containsMatchIn(text) || writes.containsMatchIn(text) || explains.containsMatchIn(text) || money.containsMatchIn(text)) return null
        val today = Regex("\\boggi\\b").containsMatchIn(text)
        val tomorrow = Regex("\\bdomani\\b").containsMatchIn(text)
        return when {
            deadlines.containsMatchIn(text) -> Question.DEADLINES.takeUnless { Regex("\\bcantier[ei]\\b").containsMatchIn(text) }
            clients.containsMatchIn(text) -> Question.CLIENTS
            past.containsMatchIn(text) || today == tomorrow || !day.containsMatchIn(text) -> null
            else -> if (today) Question.TODAY else Question.TOMORROW
        }
    }

    /** [at] zero quando non c'è un'ora precisa. */
    data class Item(val title: String, val place: String = "", val at: Long = 0L)

    fun day(name: String, items: List<Item>, late: Int, partial: Boolean, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        if (items.isEmpty()) append("$name non hai niente in programma.")
        else {
            append(name).append(if (items.size == 1) " hai una cosa." else " hai ${items.size} cose.")
            // Prima quelle con un'ora, in ordine.
            items.sortedBy { if (it.at > 0) it.at else Long.MAX_VALUE }.take(MAX_ROWS).forEach { item ->
                append("\n• ")
                if (item.at > 0) append("Alle ").append(Instant.ofEpochMilli(item.at).atZone(zone).format(hour)).append(", ")
                append(item.title.trim())
                if (item.place.isNotBlank() && item.place !in item.title) append(", ").append(item.place.trim())
            }
            more(items.size)
        }
        if (late > 0) append(if (late == 1) "\nC'è anche una cosa rimasta indietro." else "\nCi sono anche $late cose rimaste indietro.")
        if (partial) append("\nQualche dato non si legge: può mancare qualcosa.")
    }

    /** [copyOf] vale quando il server non risponde: è il giorno della copia salvata sul telefono. */
    fun deadlines(data: Obligations, copyOf: LocalDate?): String = buildString {
        val late = data.deadlines.filter { it.late }
        val next = data.deadlines.filter { !it.late && it.daysLeft <= DAYS }
        val papers = data.documents.filter { it.expires != null && (it.state == Obligations.State.EXPIRED || it.state == Obligations.State.EXPIRING) }
        if (late.isEmpty() && next.isEmpty() && papers.isEmpty()) append("Nessuna scadenza nei prossimi $DAYS giorni.")
        else {
            append("Queste sono le scadenze dei prossimi $DAYS giorni.")
            late.forEach { append("\n• In ritardo: ${it.title}, era per il ${long(it.date)}") }
            papers.forEach { append("\n• ${it.title}: ").append(if (it.state == Obligations.State.EXPIRED) "scaduto il " else "scade il ").append(long(it.expires!!)) }
            next.take(MAX_ROWS).forEach { append("\n• ${it.title}, ${long(it.date)}") }
            more(next.size)
        }
        val missing = data.documents.filter { it.state == Obligations.State.MISSING }.map { it.title }
        if (missing.isNotEmpty()) append("\nNon ancora registrati: ").append(missing.joinToString(", ")).append('.')
        copyOf?.let { append("\nIl server non risponde: sono i dati del ${long(it)}.") }
    }

    fun clients(rows: List<Pair<String, String>>, others: Int, complete: Boolean): String = buildString {
        if (rows.isEmpty()) append("Nessun cliente da seguire adesso.")
        else {
            append("Clienti da seguire:")
            rows.forEach { (name, why) -> append("\n• $name: $why") }
            if (others > 0) append(if (others == 1) "\nE un altro cliente." else "\nE altri $others clienti.")
        }
        if (!complete) append("\nQualche dato non si legge: può mancare un avviso.")
    }

    /** Senza server un «ricordami…» si salva lo stesso sul telefono, dopo la conferma. */
    data class Reminder(val title: String, val due: LocalDate?)

    private val remind = Regex("^(?:(?:ok|ehi|hey) )?(?:jarvis )?(?:ricordami|promemoria)(?: (?:di|che|per))?\\s+(.+)$", RegexOption.IGNORE_CASE)

    fun reminder(spoken: String, today: LocalDate): Reminder? {
        val raw = remind.find(spoken.trim().replace(Regex("\\s+"), " "))?.groupValues?.get(1)?.trim(' ', '.', ',') ?: return null
        if (raw.isEmpty() || raw.length > 300) return null
        // Un giorno diverso da oggi, domani e dopodomani resta scritto nel titolo: non si indovina una data.
        val due = when {
            Regex("\\bdopodomani\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> today.plusDays(2)
            Regex("\\bdomani\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> today.plusDays(1)
            Regex("\\boggi\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> today
            else -> null
        }
        return Reminder(raw.replaceFirstChar { it.titlecase(Locale.ITALIAN) }, due)
    }

    /** Quello che si legge ad alta voce: senza segni, e corto. Il resto si guarda sullo schermo. */
    fun aloud(text: String): String {
        val clean = text.replace(Regex("https?://\\S+"), "").replace(Regex("[*_#`|>]+"), "")
            .replace(Regex("\\s*\\n+\\s*(?:[•-]\\s*)?"), ". ").replace(Regex("([.:!?])\\s*\\.\\s"), "$1 ").replace(Regex("\\s+"), " ").trim()
        if (clean.length <= MAX_ALOUD) return clean
        val cut = clean.take(MAX_ALOUD)
        val end = cut.lastIndexOf(". ").takeIf { it > MAX_ALOUD / 3 } ?: cut.lastIndexOf(' ').takeIf { it > 0 } ?: (MAX_ALOUD - 1)
        return cut.take(end + 1).trim() + " Il resto è scritto qui."
    }

    private fun StringBuilder.more(size: Int) { if (size > MAX_ROWS) append("\nE altre ${size - MAX_ROWS}.") }
    private fun long(value: LocalDate): String = value.format(full)

    private val hour = DateTimeFormatter.ofPattern("H:mm", Locale.ITALIAN)
    private val full = DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)
    private const val DAYS = 30
    private const val MAX_ROWS = 8
    private const val MAX_ALOUD = 600
}
