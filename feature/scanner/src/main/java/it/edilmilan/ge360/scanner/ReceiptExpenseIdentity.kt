package it.edilmilan.ge360.scanner
import it.edilmilan.ge360.spese.FinanceRecord
import java.util.UUID
import java.nio.charset.StandardCharsets

internal object ReceiptExpenseIdentity {
    fun forDocument(uuid: String): String {
        require(uuid.isNotBlank())
        return UUID.nameUUIDFromBytes(("ge360-receipt-expense-v1:" + uuid).toByteArray(StandardCharsets.UTF_8)).toString()
    }
    /** The one expense that may complete an invoice when some of its DDT were never found. */
    fun forInvoiceDifference(uuid: String): String {
        require(uuid.isNotBlank())
        return UUID.nameUUIDFromBytes(("ge360-invoice-difference-v1:" + uuid).toByteArray(StandardCharsets.UTF_8)).toString()
    }
    fun sameMovement(a: FinanceRecord, b: FinanceRecord): Boolean =
        a.type == b.type && a.scope == b.scope && a.amount == b.amount &&
            a.date == b.date && a.category == b.category && a.jobsiteId == b.jobsiteId && a.note == b.note
}
