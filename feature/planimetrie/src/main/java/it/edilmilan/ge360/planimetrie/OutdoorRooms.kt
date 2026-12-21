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
    private val words = listOf("terraz", "balcon", "loggia", "veranda")

    fun isOutdoor(roomType: String, name: String = ""): Boolean =
        words.any { roomType.contains(it, ignoreCase = true) || name.contains(it, ignoreCase = true) }

    /** Perche' una superficie non vale per la terrazza, o null se va bene. */
    fun refusal(surface: String): String? = when (surface) {
        "SOFFITTO" -> "La terrazza è all'aperto: non ha soffitto"
        "PARETI" -> "Sulla terrazza scegli i muri uno alla volta: solo i lati che sono muri, non la ringhiera"
        else -> null
    }
}
