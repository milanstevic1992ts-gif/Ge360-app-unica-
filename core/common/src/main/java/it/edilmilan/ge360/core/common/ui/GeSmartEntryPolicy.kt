package it.edilmilan.ge360.core.common.ui

import java.text.Normalizer
import java.util.Locale
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.Instant

/** Pure UI policy; no storage or domain side effects. Stable indices are never inferred from labels. */
object GeSmartEntryPolicy {
    private fun normalized(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT).trim()

    fun matchingIndices(query: String, labels: List<String>, fixedCount: Int = 0): List<Int> {
        val tokens = normalized(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        return labels.indices.filter { index ->
            index < fixedCount.coerceIn(0, labels.size) ||
                tokens.all { it in normalized(labels[index]) }
        }
    }

    /** Suggestions never replace a typed value. */
    fun suggestedAddress(typed: String, address: String?): String? =
        address?.trim()?.takeIf { typed.isBlank() && it.isNotBlank() }

    /** Explicit quick-date selection. Keep the chosen time or use the displayed 09:00 default. */
    fun quickDueAt(now: Long, existing: Long, days: Long, zone: ZoneId): Long {
        require(days in 0..1)
        val day: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(days)
        val time = if (existing > 0) Instant.ofEpochMilli(existing).atZone(zone).toLocalTime()
            .withSecond(0).withNano(0) else LocalTime.of(9, 0)
        return day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    fun validPulse(value: String): Int? = value.trim().toIntOrNull()?.takeIf { it in 0..100 }
}
