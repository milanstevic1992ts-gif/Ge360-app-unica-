package it.edilmilan.ge360.preventivi

/**
 * Capitoli del capitolato nel PDF: un capitolo per ambiente, per qualsiasi lavoro.
 * Le voci senza ambiente vanno nei lavori generali. Una lavorazione uguale in più
 * stanze si descrive una volta sola: le altre rimandano alla prima voce.
 * Regole pure, con test ([EstimateChaptersTest]).
 */
internal object EstimateChapters {
    data class Work(val number: Int, val item: EstimateItem, val title: String, val sameAs: Int? = null)
    data class Chapter(val title: String, val works: List<Work>)

    private const val GENERAL = "Lavori generali"
    private const val SHARED = "Più ambienti"
    private const val LONG_TEXT = 160
    private val generic = setOf("", "resto della casa", "lavorazioni", "camera", "altro")
    private val outdoor = Regex("terrazz|balcon|poggiol|facciat|estern|giardin|cortil")
    private val notHome = Regex("negozi|uffici|studio|capannon|magazzin|condomin|facciat|scale|ristorant|locale commerciale|hotel|albergo")
    private val home = Regex("appartament|abitazion|villa\\b|villetta|intera casa|tutta la casa|casa intera|casa completa")

    fun rooms(item: EstimateItem): List<String> = item.room.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun isOutdoor(item: EstimateItem): Boolean =
        outdoor.containsMatchIn((item.name + " " + item.room + " " + item.section).lowercase())

    private fun active(record: EstimateRecord) = record.items.filter { it.included && !it.optional }
    private fun subject(record: EstimateRecord) = (record.title + " " + record.workType).lowercase()

    /** Casa intera: lo dice il titolo, oppure ci sono lavori in almeno tre ambienti. */
    fun isWholeHome(record: EstimateRecord): Boolean = !isNotHome(record) &&
        (home.containsMatchIn(subject(record)) || active(record).flatMap(::rooms).map { it.lowercase() }.distinct().size >= 3)

    fun isNotHome(record: EstimateRecord): Boolean =
        notHome.containsMatchIn(record.title.lowercase()) || active(record).flatMap(::rooms).any { it.lowercase().startsWith("ufficio") }

    private fun place(item: EstimateItem): String {
        val rooms = rooms(item)
        return when {
            rooms.size > 2 -> SHARED
            rooms.isNotEmpty() -> rooms.joinToString(" e ")
            item.section.trim().lowercase() in generic -> GENERAL
            else -> item.section.trim()
        }
    }

    fun of(record: EstimateRecord): List<Chapter> {
        val groups = LinkedHashMap<String, Pair<String, MutableList<EstimateItem>>>()
        for (item in active(record)) {
            val place = place(item)
            groups.getOrPut(place.lowercase()) { place to mutableListOf() }.second += item
        }
        val described = mutableMapOf<EstimateDescriptionParts, Int>()
        var number = 0
        return groups.values.map { (place, items) ->
            val title = if (place == GENERAL && groups.size == 1) "Lavorazioni" else place
            Chapter(title, items.map { item ->
                number++
                val parts = EstimateDescriptionParts.of(item)
                val first = if (parts.lines.sumOf { it.text.length } < LONG_TEXT) number else described.getOrPut(parts) { number }
                val name = item.name.trim().ifBlank { "Lavorazione" }
                Work(number, item, if (place == SHARED) "$name — ${item.room.trim()}" else name, first.takeIf { it != number })
            })
        }
    }
}
