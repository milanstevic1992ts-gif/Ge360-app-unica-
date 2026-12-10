package it.edilmilan.ge360.spese

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** An explicit link to an existing cash movement; no second payment ledger. */
object InvoicePaymentLink {
    data class Ref(val documentId: String, val key: String) {
        init {
            require(UUID.fromString(documentId).toString() == documentId)
            require(UUID.fromString(key).toString() == key)
        }
        fun marker() = "[GE360-INVOICE:" + documentId + ":" + key + "]"
    }
    fun identity(documentId: String, supplier: String, number: String, date: String): Ref {
        fun norm(s: String) = s.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        require(supplier.isNotBlank() && number.isNotBlank())
        val parts = listOf(norm(supplier), norm(number).replace(" ", ""), LocalDate.parse(date).toString())
        val key = UUID.nameUUIDFromBytes(("ge360.invoice.v1:" + parts.joinToString("") {
            it.length.toString() + ":" + it
        }).toByteArray(Charsets.UTF_8)).toString()
        return Ref(documentId, key)
    }
    private val markerRx = Regex("(?m)^\\[GE360-INVOICE:([0-9a-f-]{36}):([0-9a-f-]{36})]$")
    fun refs(note: String): List<Ref> = markerRx.findAll(note).mapNotNull {
        runCatching { Ref(it.groupValues[1], it.groupValues[2]) }.getOrNull()
    }.toList()
    fun hasMarker(note: String): Boolean = "[GE360-INVOICE:" in note
    fun eligible(row: FinanceRecord, jobsite: String): Boolean =
        row.type == FinanceType.EXPENSE && row.scope == FinanceScope.BUSINESS &&
            row.jobsiteId == jobsite && row.ge360Id.isNotBlank() && row.amount.isFinite() &&
            row.amount > 0 && runCatching {
                EconomicEngine.euroDouble(EconomicEngine.cents(row.amount)) == row.amount &&
                    !LocalDate.parse(row.date).isAfter(LocalDate.now())
            }.getOrDefault(false) &&
            row.fireflyStatus != FireflySyncStatus.UNCERTAIN &&
            !it.edilmilan.ge360.core.common.economy.ExpenseControlPolicy.generatedCompensation(row.ge360Id)

    fun linked(rows: List<FinanceRecord>, ref: Ref): List<FinanceRecord> =
        rows.filter { refs(it.note).any { r -> r.documentId == ref.documentId || r.key == ref.key } }

    fun balance(total: Long, rows: List<FinanceRecord>, ref: Ref, site: String): EconomicEngine.Balance {
        require(total > 0 && rows.all { eligible(it, site) && refs(it.note) == listOf(ref) } &&
            rows.map { it.ge360Id }.distinct().size == rows.size) { "Collegamenti da verificare" }
        return EconomicEngine.balance(total, EconomicEngine.sum(rows.map { EconomicEngine.cents(it.amount) }))
    }
}
