package it.edilmilan.ge360

/**
 * «io e Marco tutto il giorno, Ana mezza»: chi ha lavorato e quanto. Senza Android, con test.
 */
internal object CrewSay {
    data class Person(val id: String, val name: String, val me: Boolean = false)

    private val half = setOf("mezza", "mezzo", "meta")
    private val whole = setOf("intera", "intero", "piena", "tutto", "tutta", "giornata", "giornate")
    private val speaks = setOf("lavorato", "giornata", "giornate", "mezza", "mezzo", "presenti", "presente")
    private val others = setOf("domani", "portare", "comprare", "prendere", "chiamare", "ricordami", "quanto", "quante", "quando", "perche", "cosa", "chi", "non", "nessuno", "da")

    /** [asked]: Jarvis ha appena chiesto chi ha lavorato, quindi bastano i nomi. Vuoto se non parla di presenze. */
    fun parse(spoken: String, people: List<Person>, asked: Boolean): Map<String, Double> {
        val words = FieldOrder.keysOf(spoken)
        if (words.isEmpty() || words.any { it in others } || (!asked && words.none { it in speaks })) return emptyMap()
        val out = linkedMapOf<String, Double>()
        val waiting = mutableListOf<String>()
        var carry: Double? = null
        words.forEachIndexed { i, word ->
            if (word == ",") { carry = null; return@forEachIndexed }
            val person = if (word == "io") people.firstOrNull { it.me } else people.filter { p -> FieldOrder.keysOf(p.name).any { it.length > 2 && FieldOrder.likeness(word, it) > 0 } }.singleOrNull()
            if (person != null) {
                val ahead = carry
                if (ahead != null) out[person.id] = ahead else waiting += person.id
                return@forEachIndexed
            }
            // «mezza giornata» vale mezza: la seconda parola non cambia la prima.
            val hours = when {
                word in half -> JobsiteToday.HALF
                word in whole -> if (words.getOrNull(i - 1).let { it in half || it in whole }) return@forEachIndexed else JobsiteToday.FULL
                words.getOrNull(i + 1) in setOf("ore", "ora", "h") -> word.replace(',', '.').toDoubleOrNull() ?: FieldOrder.numberOf(word)?.toDouble()
                else -> null
            }?.takeIf { it in 0.5..16.0 } ?: return@forEachIndexed
            if (waiting.isEmpty()) carry = hours else { waiting.forEach { out[it] = hours }; waiting.clear() }
        }
        waiting.forEach { out[it] = JobsiteToday.FULL }
        return out
    }

    fun said(rows: List<Pair<Person, Double>>): String {
        fun amount(hours: Double) = when (hours) { JobsiteToday.FULL -> "giornata intera"; JobsiteToday.HALF -> "mezza"; else -> SiteDayPlanner.number(hours) + " ore" }
        return rows.groupBy { it.second }.entries.joinToString(", ") { (hours, own) -> own.map { if (it.first.me) "tu" else it.first.name }.let { n -> if (n.size < 2) n.joinToString() else n.dropLast(1).joinToString(", ") + " e " + n.last() } + " " + amount(hours) }
    }
}
