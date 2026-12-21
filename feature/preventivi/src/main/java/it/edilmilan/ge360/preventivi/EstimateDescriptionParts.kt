package it.edilmilan.ge360.preventivi

/**
 * Divide la descrizione di una voce nelle parti da impaginare nel PDF:
 * titoli delle fasi ("3. Demolizioni."), testo e riferimenti tecnici.
 * Regole pure, con test ([EstimateDescriptionPartsTest]).
 */
internal data class EstimateDescriptionParts(val lines: List<Line>, val references: String) {
    data class Line(val text: String, val heading: Boolean = false)

    companion object {
        private const val REFERENCES = "Riferimenti tecnici, ove applicabili:"
        private val numbered = Regex("^\\d{1,2}\\. (\\S.{0,110})$")

        fun of(item: EstimateItem): EstimateDescriptionParts =
            parse(WorkDescriptions.forItem(item.priceListCode, item.name, item.description))

        fun parse(description: String): EstimateDescriptionParts {
            val source = description.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val (refs, body) = source.partition { it.startsWith(REFERENCES) }
            val lines = body.mapIndexed { i, line ->
                // È il titolo di una fase solo se sotto c'è il suo testo: un elenco numerato resta un elenco.
                val next = body.getOrNull(i + 1)
                if (numbered.matches(line) && next != null && !numbered.matches(next) && next[0] !in "•-") Line(line.removeSuffix("."), true)
                else Line(line.removePrefix("•").removePrefix("-").trim())
            }.filter { it.text.isNotEmpty() }
            return EstimateDescriptionParts(lines, refs.joinToString(" ") { it.removePrefix(REFERENCES).trim() })
        }
    }
}
