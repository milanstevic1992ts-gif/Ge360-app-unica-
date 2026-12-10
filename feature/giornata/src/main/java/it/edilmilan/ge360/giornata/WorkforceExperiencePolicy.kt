package it.edilmilan.ge360.giornata

/** Read-only filtering and presentation; no calculations or ledger writes. */
internal object WorkforceExperiencePolicy {
    fun matches(person: String, owner: String?, site: String, fixedSite: String?, activeAllocations: List<String>): Boolean =
        (person.isBlank() || owner == person) &&
            (site.isBlank() || fixedSite == site || site in activeAllocations)

    fun compensationLabel(mode: CompensationMode?, description: String): String = when {
        mode == CompensationMode.WEEKLY -> "Settimanale"
        mode == CompensationMode.PIECEWORK && description.startsWith("GE360_WORKFORCE_QTY_V1|") -> "Cottimo al m²"
        mode == CompensationMode.PIECEWORK && (description == "A corpo" || description.startsWith("A corpo · ")) -> "A corpo"
        mode == CompensationMode.PIECEWORK -> "A cottimo / prestazione"
        else -> "Tipo non disponibile"
    }
}
