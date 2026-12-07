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

    enum class Scope { ALL, FAVORITES, RECENT }

    internal fun normalized(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT),
        Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    internal fun words(text: String): List<String> = normalized(text).trim()
        .split(Regex("\\s+")).filter { it.isNotBlank() }

    fun toggleFavorite(current: Set<String>, code: String): Set<String> =
        if (code.isBlank()) current else if (code in current) current - code else current + code

    fun search(rows: List<QuickWorkChoice>, query: String, category: String,
               recent: List<String>, favorites: Set<String> = emptySet(),
               scope: Scope = Scope.ALL): List<QuickWorkChoice> {
        val words = words(query)
        val ranks = recent.withIndex().associate { it.value to it.index }
        return rows.filter { row ->
            val haystack = normalized(listOf(row.code, row.name, row.category, row.unit, row.keywords).joinToString(" "))
            val inScope = when (scope) {
                Scope.ALL -> true
                Scope.FAVORITES -> row.code in favorites
                Scope.RECENT -> row.code in ranks
            }
            inScope && (category == "Tutte" || row.category == category) && words.all { it in haystack }
        }.sortedWith(compareBy<QuickWorkChoice> {
            if (scope != Scope.RECENT && it.code in favorites) 0 else 1
        }.thenBy { ranks[it.code] ?: Int.MAX_VALUE }
            .thenBy { it.price == null }.thenBy { normalized(it.name) })
    }
}
