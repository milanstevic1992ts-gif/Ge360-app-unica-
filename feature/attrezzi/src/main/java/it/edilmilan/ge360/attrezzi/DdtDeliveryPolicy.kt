package it.edilmilan.ge360.attrezzi

import it.edilmilan.ge360.scanner.DdtLineParser
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

internal object DdtDeliveryPolicy {
    data class Identity(val documentId: String, val supplier: String, val number: String, val date: String) {
        private fun norm(s: String) = s.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        fun key(): String {
            require(UUID.fromString(documentId).toString() == documentId)
            require(supplier.isNotBlank() && number.isNotBlank())
            val day = LocalDate.parse(date).toString()
            val parts = listOf(norm(supplier), norm(number).replace(" ", ""), day)
            return UUID.nameUUIDFromBytes(("ge360.ddt.v1:" + parts.joinToString("") { it.length.toString() + ":" + it })
                .toByteArray(Charsets.UTF_8)).toString()
        }
        fun marker(): String = "[GE360-DDT:" + key() + ":" + documentId + "]"
    }
    data class Line(val materialId: String, val unit: String, val quantity: BigDecimal)
    fun sameUnit(a: String, b: String): Boolean {
        val aa = DdtLineParser.normalizeUnit(a) ?: a.trim().lowercase(Locale.ROOT)
        val bb = DdtLineParser.normalizeUnit(b) ?: b.trim().lowercase(Locale.ROOT)
        return aa.isNotBlank() && aa == bb
    }
    fun grouped(lines: List<Line>): List<Line> {
        require(lines.isNotEmpty() && lines.size <= 100) { "Conferma da 1 a 100 righe" }
        return lines.groupBy { it.materialId }.toSortedMap().map { (id, rows) ->
            require(id.isNotBlank() && rows.all { it.quantity.signum() > 0 && sameUnit(it.unit, rows.first().unit) }) {
                "Materiale o unità incoerente"
            }
            val total = rows.fold(BigDecimal.ZERO) { acc, line -> acc.add(line.quantity) }
            require(total.toDouble().isFinite() && BigDecimal.valueOf(total.toDouble()).compareTo(total) == 0) {
                "Quantità non rappresentabile senza perdita"
            }
            Line(id, rows.first().unit, total)
        }
    }
    fun movementId(key: String, materialId: String): String =
        UUID.nameUUIDFromBytes(("ge360.ddt.load.v1:" + key + ":" + materialId).toByteArray(Charsets.UTF_8)).toString()
    fun matchesMarker(note: String, identity: Identity): Boolean {
        val marker = note.substringBefore(']')
        return marker.startsWith("[GE360-DDT:") &&
            (marker.startsWith("[GE360-DDT:" + identity.key() + ":") || marker.endsWith(":" + identity.documentId))
    }
}
