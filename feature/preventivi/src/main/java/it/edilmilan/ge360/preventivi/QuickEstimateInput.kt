package it.edilmilan.ge360.preventivi

import java.util.Locale

internal data class QuickWorkChoice(
    val code: String, val name: String, val category: String, val unit: String, val price: Double?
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

    fun search(rows: List<QuickWorkChoice>, query: String, category: String,
               recent: List<String>): List<QuickWorkChoice> {
        val words = query.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val ranks = recent.withIndex().associate { it.value to it.index }
        return rows.filter { row ->
            val haystack = listOf(row.code, row.name, row.category, row.unit).joinToString(" ").lowercase(Locale.ROOT)
            (category == "Tutte" || row.category == category) && words.all { it in haystack }
        }.sortedWith(compareBy<QuickWorkChoice> { ranks[it.code] ?: Int.MAX_VALUE }
            .thenBy { it.price == null }.thenBy { it.name.lowercase(Locale.ROOT) })
    }
}
