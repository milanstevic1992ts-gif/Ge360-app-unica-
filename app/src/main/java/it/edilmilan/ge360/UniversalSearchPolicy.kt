package it.edilmilan.ge360

import java.text.Normalizer
import java.util.Locale

internal object UniversalSearchPolicy {
    const val MIN_QUERY = 2
    const val MAX_PER_GROUP = 12
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT).trim()

    fun matches(query: String, label: String, aliases: String = ""): Boolean {
        val tokens = normalize(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        val text = normalize("$label $aliases")
        return tokens.all { it in text }
    }

    fun shouldSearchRecords(query: String): Boolean =
        query.trim().length >= MIN_QUERY && query.any { it.isLetterOrDigit() }
}
