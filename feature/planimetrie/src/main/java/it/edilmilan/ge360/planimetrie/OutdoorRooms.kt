package it.edilmilan.ge360.planimetrie

/**
 * Terrazze e balconi: sono all'aperto, quindi niente soffitto e niente
 * "pareti della stanza" (perimetro per altezza, come se avessero 4 muri).
 * I muri veri si scelgono uno alla volta: di solito uno o due lati, il resto
 * e' ringhiera o parapetto.
 *
 * Regole pure, con test ([OutdoorRoomsTest]).
 */
object OutdoorRooms {
    /** Nella nota del lato: non e' un muro (ringhiera, parapetto, apertura). */
    const val OPEN_MARK = "[LATO_APERTO]"

    private val words = listOf("terraz", "balcon", "loggia", "veranda")

    fun isOutdoor(roomType: String, name: String = ""): Boolean =
        words.any { roomType.contains(it, ignoreCase = true) || name.contains(it, ignoreCase = true) }

    /** Perche' una superficie non vale per la terrazza, o null se va bene. */
    fun refusal(surface: String): String? = when (surface) {
        "SOFFITTO" -> "La terrazza è all'aperto: non ha soffitto"
        "PARETI" -> "Sulla terrazza scegli i muri uno alla volta: solo i lati che sono muri, non la ringhiera"
        else -> null
    }

    fun isOpen(note: String): Boolean = note.contains(OPEN_MARK)

    /** Segna o toglie "lato aperto" lasciando il resto della nota (e le aperture) com'e'. */
    fun withOpen(note: String, open: Boolean): String {
        val clean = note.replace(OPEN_MARK + "\n", "").replace(OPEN_MARK, "")
        return if (open) OPEN_MARK + "\n" + clean else clean
    }

    /** Il battiscopa della terrazza: solo lungo i lati che sono muri. */
    fun skirtingLength(sides: List<Pair<Double, Boolean>>): Double =
        Math.round(sides.filterNot { it.second }.sumOf { it.first.coerceAtLeast(0.0) } * 100.0) / 100.0

    /** I lati da non disegnare in 3D, per indice di lato. */
    fun openEdges(notes: List<String>): Set<Int> = notes.indices.filter { isOpen(notes[it]) }.toSet()
}
