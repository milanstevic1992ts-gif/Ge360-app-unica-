package it.edilmilan.ge360

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Scadenze e documenti come li tiene il server. Senza Android, con test. */
internal data class Obligations(val todo: List<Todo>, val deadlines: List<Deadline>, val documents: List<Document>) {
    data class Todo(val id: String, val title: String, val note: String)
    data class Deadline(val id: String, val title: String, val note: String, val date: LocalDate, val daysLeft: Int, val late: Boolean)
    data class Document(val kind: String, val title: String, val expires: LocalDate?, val daysLeft: Int?, val state: State)
    enum class State { MISSING, VALID, EXPIRING, EXPIRED }
    data class Tax(val year: Int, val total: Long, val percent: Int?, val notes: List<String>)

    companion object {
        /** Il DURC parte dal giorno della richiesta; la patente a crediti non scade. */
        const val DURC = "durc"
        const val LICENCE = "patente_crediti"
        const val WASTE_TODO = "albo-iscrizione"
        private val short = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)
        private val full = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)

        /** Quelle gia' fatte non si mostrano; quelle passate da poco restano, in cima. */
        fun parse(o: JSONObject) = Obligations(
            todo = rows(o, "todo").map { Todo(it.getString("id"), it.optString("title"), it.optString("note")) },
            deadlines = rows(o, "deadlines").filter { it.optString("state") != "done" && it.optBoolean("certain", true) }.mapNotNull { d ->
                date(d.optString("date"))?.let { Deadline(d.getString("id"), d.optString("title"), d.optString("note"), it, d.optInt("daysLeft"), d.optString("state") == "late") }
            }.sortedBy { it.date },
            documents = rows(o, "documents").map { d ->
                Document(d.getString("kind"), d.optString("title"), if (d.isNull("expiresOn")) null else date(d.optString("expiresOn")),
                    if (d.isNull("daysLeft")) null else d.optInt("daysLeft"),
                    State.entries.firstOrNull { it.name.equals(d.optString("state"), true) } ?: State.MISSING)
            }.sortedBy { listOf(State.EXPIRED, State.EXPIRING, State.VALID, State.MISSING).indexOf(it.state) })

        fun tax(o: JSONObject) = Tax(o.optInt("year"), o.optLong("totalCents"), if (o.isNull("setAsidePercent")) null else o.optInt("setAsidePercent"),
            (o.optJSONArray("notes") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } })

        fun detail(d: Document): String = when (d.state) {
            State.MISSING -> "Tocca per segnarlo"
            State.EXPIRED -> "Scaduto il " + d.expires?.format(full)
            else -> d.expires?.let { "Scade il " + it.format(full) } ?: "Presente"
        }

        fun shortDate(value: LocalDate): String = value.format(short)

        private fun date(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()
        private fun rows(o: JSONObject, key: String): List<JSONObject> =
            (o.optJSONArray(key) ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
    }
}
