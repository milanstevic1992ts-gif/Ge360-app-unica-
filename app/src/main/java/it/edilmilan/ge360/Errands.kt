package it.edilmilan.ge360

import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * Le commissioni che Milan ha dettato a Jarvis: la checklist del giorno, il promemoria e la domanda «hai preso?».
 * Le cose stanno nelle liste del cantiere; qui c'è solo per quando servono. Senza Android, con test.
 */
internal object Errands {
    enum class Kind { BRING, BUY, TODO }

    /** [due] vuoto: appena puoi, quindi ogni giorno di lavoro finché non è fatta. */
    data class Item(val id: String, val siteId: String, val site: String, val name: String, val amount: String, val kind: Kind, val due: LocalDate?, val done: Boolean = false)

    fun forDay(items: List<Item>, day: LocalDate, today: LocalDate): List<Item> = items.filter { item ->
        val due = item.due
        if (day == today) due == null || !due.isAfter(today) else due == day
    }.sortedWith(compareBy({ it.done }, { it.kind != Kind.BUY }, { it.site }, { it.name }))

    /** Quello di cui chiedere: solo cose ancora aperte. */
    fun open(items: List<Item>, today: LocalDate) = forDay(items, today, today).filter { !it.done }

    private fun things(rows: List<Item>) = rows.groupBy { it.site }.entries.joinToString("; ") { (site, own) ->
        join(own.map { (it.name + if (it.amount.isEmpty()) "" else " (${it.amount})").replaceFirstChar { c -> c.lowercase(Locale.ITALIAN) } }) + if (site.isEmpty()) "" else " per $site" }

    private fun join(parts: List<String>) = if (parts.size < 2) parts.joinToString("") else parts.dropLast(1).joinToString(", ") + " e " + parts.last()

    /** Mattina: cosa caricare, comprare e fare oggi. */
    fun morning(items: List<Item>, today: LocalDate): String? = summary(open(items, today))

    fun summary(rows: List<Item>): String? = listOf(Kind.BUY to "Da comprare: ", Kind.BRING to "Da portare: ", Kind.TODO to "Da fare: ")
        .mapNotNull { (kind, label) -> rows.filter { it.kind == kind }.takeIf { it.isNotEmpty() }?.let { label + things(it) } }.takeIf { it.isNotEmpty() }?.joinToString("\n")

    fun question(items: List<Item>, today: LocalDate): String? {
        val rows = open(items, today)
        val taken = rows.filter { it.kind != Kind.TODO }
        val todo = rows.filter { it.kind == Kind.TODO }
        return listOfNotNull(taken.takeIf { it.isNotEmpty() }?.let { "Hai preso " + things(it) + "?" }, todo.takeIf { it.isNotEmpty() }?.let { "Hai fatto: " + things(it) + "?" })
            .takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    data class Answer(val done: List<Item>, val left: List<Item>)

    private val yes = Regex("^(?:s[iì]|certo|ok|tutto|fatto|preso|presi|presa|prese)(?:\\s|$)")
    private val no = Regex("^(?:no|niente|nessuna|nessuno|non ancora|non l'ho|ancora no|dopo|più tardi)(?:\\s|$)")
    /** «portare la colla» è un ordine nuovo, «ho preso la colla» è la risposta. */
    private val order = Regex("\\b(?:portare|comprare|prendere|serve|servono|togli\\w*|cancella\\w*|aggiungi\\w*|ricordami|cosa)\\b")
    private val past = Regex("\\b(?:pres[oaie]|comprat[oaie]|portat[oaie]|fatt[oaie]|solo|ok|si)\\b|sì")
    private val negative = Regex("\\b(?:no|non|manca|mancano|tranne|meno|senza|niente)\\b")

    /** «sì», «non ancora», «sì, manca la pittura», «ho preso solo la colla». Null se non è una risposta alla domanda. */
    fun answer(spoken: String, asked: List<Item>): Answer? {
        val text = spoken.trim().lowercase(Locale.ITALIAN).replace('’', '\'').replace(Regex("[.!?]+"), " ").trim()
        if (asked.isEmpty() || text.isEmpty() || order.containsMatchIn(text)) return null
        val good = mutableSetOf<Item>(); val bad = mutableSetOf<Item>()
        // «la pittura no, la colla sì»: ogni pezzo vale per le cose che nomina.
        text.replace(Regex("\\b(tranne|meno|manca|mancano|ma non)\\b(?=\\s+\\S)"), ", $1").split(Regex("\\s*,\\s*|\\s+ma\\s+")).forEach { piece ->
            val named = piece.split(Regex("\\s+e\\s+")).flatMap { FieldOrder.pick(it.replace(negative, " ").replace(Regex("\\b(?:ho|abbiamo|pres[oaie]|comprat[oaie]|solo|sì|si|tutto|fatto|portat[oaie])\\b"), " "), asked) { i -> i.name } }
            if (negative.containsMatchIn(piece.removePrefix("no "))) bad += named else good += named
        }
        bad -= good.intersect(bad)
        return when {
            good.isNotEmpty() && !past.containsMatchIn(text) && bad.isEmpty() -> null
            good.isNotEmpty() -> Answer(asked.filter { it in good || yes.containsMatchIn(text) && "solo" !in text && it !in bad }, asked.filter { it !in good && !(yes.containsMatchIn(text) && "solo" !in text && it !in bad) })
            bad.isNotEmpty() -> Answer(asked - bad, asked.filter { it in bad })
            text.split(' ').size > 6 -> null
            no.containsMatchIn(text) -> Answer(emptyList(), asked)
            yes.containsMatchIn(text) || Regex("\\bpreso tutto\\b|\\btutto preso\\b|\\bfatto tutto\\b").containsMatchIn(text) -> Answer(asked, emptyList())
            else -> null
        }
    }

    fun said(answer: Answer, next: String): String = listOfNotNull(
        answer.done.takeIf { it.isNotEmpty() }?.let { if (answer.left.isEmpty()) "Bene, tutto segnato." else "Segnato: " + things(it) + "." },
        answer.left.takeIf { it.isNotEmpty() }?.let { "Te lo richiedo $next: " + things(it) + "." }).joinToString(" ")

    /** Solo quando serve: la cosa, il cantiere e lo stato si leggono sempre dagli archivi. */
    fun decode(raw: String?): Map<String, String> = runCatching { JSONObject(raw.orEmpty()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())
    fun encode(due: Map<String, String>): String = JSONObject(due).toString()
}
