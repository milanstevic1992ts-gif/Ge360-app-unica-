package it.edilmilan.ge360.core.common.economy

import java.math.BigDecimal

/**
 * Euro typed by hand, in cents.
 *
 * Phone keyboards offer either "," or "." as the decimal key, so both are accepted:
 * 550,50 and 550.50 are the same amount, 1.200 is one thousand two hundred.
 * Anything doubtful returns null: a wrong payment is worse than asking again.
 */
object MoneyInput {
    private val plain = Regex("^\\d{1,9}$")
    private val decimal = Regex("^\\d{1,9}[.,]\\d{1,2}$")
    private val thousands = Regex("^[1-9]\\d{0,2}(\\.\\d{3})+(,\\d{1,2})?$")

    fun cents(raw: String): Long? {
        val trimmed = raw.trim()
        val value = when {
            trimmed.startsWith("€") -> trimmed.drop(1).trimStart()
            trimmed.endsWith("€") -> trimmed.dropLast(1).trimEnd()
            else -> trimmed
        }
        if (value.length > 15) return null
        val normalized = when {
            plain.matches(value) -> value
            decimal.matches(value) -> value.replace(',', '.')
            thousands.matches(value) -> value.replace(".", "").replace(',', '.')
            else -> return null
        }
        if (normalized.substringBefore('.').length > 9) return null
        return BigDecimal(normalized).movePointRight(2).longValueExact()
    }

    fun format(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString().replace('.', ',')
}
