package it.edilmilan.ge360.spese
import java.util.Locale

internal object SmartExpenseEntry {
    fun suggestedCategory(note: String, allowed: List<String>): String? {
        val words = Regex("[\\p{L}\\p{N}]+").findAll(note.lowercase(Locale.ROOT)).map { it.value }.toSet()
        val rules = linkedMapOf(
            "Materiali" to setOf("cemento", "malta", "piastrelle", "cartongesso", "stucco", "vernice", "colla", "materiali"),
            "Carburante" to setOf("diesel", "gasolio", "benzina", "carburante"),
            "Attrezzi" to setOf("trapano", "avvitatore", "utensili", "attrezzi"),
            "Smaltimenti" to setOf("smaltimento", "discarica", "macerie"),
            "Noleggi" to setOf("noleggio"),
            "Trasporti" to setOf("trasporto", "trasporti")
        )
        return rules.filter { (category, tokens) -> category in allowed && words.any { it in tokens } }.keys.singleOrNull()
    }

    fun frequentSuppliers(notes: List<String>): List<String> =
        notes.mapNotNull { note ->
            val parts = note.split(" · ")
            parts.firstOrNull()?.trim()?.takeIf {
                it.isNotBlank() && parts.size >= 2 && parts[1] in setOf("SCONTRINO", "FATTURA", "RICEVUTA")
            }
        }.groupBy { it.lowercase(Locale.ROOT) }.values
            .sortedWith(compareByDescending<List<String>> { it.size }.thenBy { it.first().lowercase(Locale.ROOT) })
            .take(5).map { it.first() }

    fun recentSites(ids: List<String>, available: Set<String>): List<String> =
        ids.filter { it.isNotBlank() && it in available }.distinct().take(5)
}
