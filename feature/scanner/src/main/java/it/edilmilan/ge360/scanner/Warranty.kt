package it.edilmilan.ge360.scanner

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val warrantyTerms = listOf(1, 2, 3, 5)
internal val receiptDateFormat = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ITALY)

internal fun ScannerDocument.warrantyEnd(): LocalDate? {
    if (warrantyYears !in warrantyTerms) return null
    return runCatching { LocalDate.parse(documentDate).plusYears(warrantyYears.toLong()) }.getOrNull()
}

internal fun ScannerDocument.warrantyLabel(today: LocalDate = LocalDate.now()): String {
    val end = warrantyEnd() ?: return if (warrantyYears in warrantyTerms) "Data da verificare" else "Durata da indicare"
    val date = end.format(receiptDateFormat)
    return when {
        today > end -> "Scaduta il $date"
        today == end -> "Scade oggi · $date"
        else -> "Attiva fino al $date"
    }
}
