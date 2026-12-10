package it.edilmilan.ge360.preventivi

import java.util.Locale
import java.text.Normalizer

internal data class QuickWorkChoice(
    val code: String, val name: String, val category: String, val unit: String, val price: Double?,
    val keywords: String = ""
)

internal object QuickEstimateInput {
    private val decimal = Regex("""[+-]?(?:\d+(?:[.,]\d+)?|[.,]\d+)""")

    /** Accept comma or dot as decimal separator; reject ambiguous grouping and invalid values. */
    fun number(raw: String, signed: Boolean = false): Double? {
        val text = raw.trim()
        if (!decimal.matches(text)) return null
        return text.replace(',', '.').toDoubleOrNull()?.takeIf {
            it.isFinite() && (signed || it >= 0.0)
        }
    }

    enum class Scope { ALL, FAVORITES, RECENT, RELATED }

    internal fun normalized(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT),
        Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    internal fun words(text: String): List<String> = normalized(text).trim()
        .split(Regex("\\s+")).filter { it.isNotBlank() }

    /** Display-only grouping: never changes persisted price-list categories or codes. */
    fun catalogCategory(code: String, rawCategory: String): String {
        if (code == "CAP-20" || code == "CAP-21" || code.startsWith("IMP-")) return "Impermeabilizzazioni"
        if (code == "CAP-37") return "Isolamenti"
        if (code == "CAP-30" || code == "CAP-31") return "Porte e serramenti"
        if (code in setOf("CAP-18", "CAP-19")) return "Battiscopa e profili"
        return when (normalized(rawCategory.trim())) {
            "rasature e pitturazioni", "pitture e finiture" -> "Pitture e rasature"
            "pavimenti", "pavimenti e rivestimenti" -> "Pavimenti e rivestimenti"
            "cartongesso", "cartongesso e vani tecnici" -> "Cartongesso"
            "bagni a corpo", "impermeabilizzazioni e bagno" -> "Bagni"
            "murature e ripristini", "chiusura tracce" -> "Muratura e ripristini"
            "massetti e supporti" -> "Massetti e sottofondi"
            "esterni" -> "Terrazze ed esterni"
            else -> rawCategory.trim().ifBlank { "Personalizzate" }
        }
    }

    fun categoryCounts(rows: List<QuickWorkChoice>): List<Pair<String, Int>> =
        rows.groupingBy { it.category }.eachCount().toList().sortedBy { normalized(it.first) }

    fun browsingCategories(query: String, category: String?, scope: Scope): Boolean =
        query.isBlank() && category == null && scope == Scope.ALL

    fun toggleFavorite(current: Set<String>, code: String): Set<String> =
        if (code.isBlank()) current else if (code in current) current - code else current + code

    fun search(rows: List<QuickWorkChoice>, query: String, category: String,
               recent: List<String>, favorites: Set<String> = emptySet(),
               scope: Scope = Scope.ALL, related: Set<String> = emptySet()): List<QuickWorkChoice> {
        val words = words(query)
        val ranks = recent.withIndex().associate { it.value to it.index }
        return rows.filter { row ->
            val haystack = normalized(listOf(row.code, row.name, row.category, row.unit, row.keywords).joinToString(" "))
            val inScope = when (scope) {
                Scope.ALL -> true
                Scope.FAVORITES -> row.code in favorites
                Scope.RECENT -> row.code in ranks
                Scope.RELATED -> row.code in related
            }
            inScope && (category == "Tutte" || row.category == category) && words.all { it in haystack }
        }.sortedWith(compareBy<QuickWorkChoice> {
            if (scope != Scope.RECENT && it.code in favorites) 0 else 1
        }.thenBy { ranks[it.code] ?: Int.MAX_VALUE }
            .thenBy { it.price == null }.thenBy { normalized(it.name) })
    }
}
