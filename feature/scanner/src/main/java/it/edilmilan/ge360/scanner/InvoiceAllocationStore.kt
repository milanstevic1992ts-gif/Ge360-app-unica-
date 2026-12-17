package it.edilmilan.ge360.scanner

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.math.BigDecimal

/**
 * Ripartizione confermata di una fattura sui cantieri: costo per cantiere (imponibile)
 * e IVA a credito per cantiere. NON e' un'uscita di cassa: i pagamenti della fattura
 * restano registrati a parte, cosi' lo stesso costo non viene contato due volte.
 */
class InvoiceAllocationStore(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
    data class Row(
        val invoiceId: String,
        val jobsiteId: String,
        val jobsiteTitle: String,
        val ddtNumbers: String,
        val taxableCents: Long,
        val vatCents: Long,
        val estimated: Boolean,
        val invoiceFingerprint: String,
        val confirmedAt: Long
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS invoice_allocation(
            invoice_id TEXT NOT NULL,
            jobsite_id TEXT NOT NULL,
            jobsite_title TEXT NOT NULL,
            ddt_numbers TEXT NOT NULL,
            taxable_cents INTEGER NOT NULL,
            vat_cents INTEGER NOT NULL,
            estimated INTEGER NOT NULL,
            invoice_fingerprint TEXT NOT NULL,
            confirmed_at INTEGER NOT NULL,
            PRIMARY KEY(invoice_id, jobsite_id))"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_invoice_allocation_jobsite ON invoice_allocation(jobsite_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Sostituisce per intero la ripartizione della fattura. */
    fun confirm(invoice: ScannerDocument, result: MonthlyInvoiceAllocation.Result, now: Long = System.currentTimeMillis()): List<Row> {
        require(result.shares.isNotEmpty()) { "Nessuna ripartizione da confermare" }
        require(result.shares.none { it.jobsiteId.isBlank() }) { "Assegna un cantiere a tutti i DDT prima di confermare" }
        val rows = rows(invoice, result, now)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("invoice_allocation", "invoice_id=?", arrayOf(invoice.ge360Id))
            rows.forEach { row ->
                db.insertOrThrow("invoice_allocation", null, ContentValues().apply {
                    put("invoice_id", row.invoiceId); put("jobsite_id", row.jobsiteId)
                    put("jobsite_title", row.jobsiteTitle); put("ddt_numbers", row.ddtNumbers)
                    put("taxable_cents", row.taxableCents); put("vat_cents", row.vatCents)
                    put("estimated", if (row.estimated) 1 else 0)
                    put("invoice_fingerprint", row.invoiceFingerprint); put("confirmed_at", row.confirmedAt)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return rows
    }

    fun clear(invoiceId: String) {
        writableDatabase.delete("invoice_allocation", "invoice_id=?", arrayOf(invoiceId))
    }

    fun forInvoice(invoiceId: String): List<Row> = query("invoice_id=?", invoiceId)

    /** Costo (imponibile) e IVA a credito arrivati a un cantiere dalle fatture ripartite. */
    fun forJobsite(jobsiteId: String): List<Row> = query("jobsite_id=?", jobsiteId)

    private fun query(where: String, arg: String): List<Row> =
        readableDatabase.query("invoice_allocation", null, where, arrayOf(arg), null, null, "confirmed_at DESC").use { c ->
            val out = mutableListOf<Row>()
            while (c.moveToNext()) out += Row(
                invoiceId = c.getString(c.getColumnIndexOrThrow("invoice_id")),
                jobsiteId = c.getString(c.getColumnIndexOrThrow("jobsite_id")),
                jobsiteTitle = c.getString(c.getColumnIndexOrThrow("jobsite_title")),
                ddtNumbers = c.getString(c.getColumnIndexOrThrow("ddt_numbers")),
                taxableCents = c.getLong(c.getColumnIndexOrThrow("taxable_cents")),
                vatCents = c.getLong(c.getColumnIndexOrThrow("vat_cents")),
                estimated = c.getInt(c.getColumnIndexOrThrow("estimated")) == 1,
                invoiceFingerprint = c.getString(c.getColumnIndexOrThrow("invoice_fingerprint")),
                confirmedAt = c.getLong(c.getColumnIndexOrThrow("confirmed_at"))
            )
            out
        }

    companion object {
        const val DB_NAME = "ge360_ripartizioni.db"
        const val DB_VERSION = 1

        /** L'IVA si divide con gli stessi pesi dell'imponibile, al centesimo. */
        fun rows(invoice: ScannerDocument, result: MonthlyInvoiceAllocation.Result, now: Long): List<Row> {
            val vat = InvoiceIntelligence.stored(invoice.vatAmount) ?: 0L
            val vatShares = if (vat > 0L) MonthlyInvoiceAllocation.split(vat,
                result.shares.associate { it.jobsiteId to BigDecimal.valueOf(it.taxableCents.coerceAtLeast(1L)) })
                else emptyMap()
            val fingerprint = DocumentReconciliation.fingerprint(invoice)
            return result.shares.map { share ->
                Row(invoice.ge360Id, share.jobsiteId, share.jobsiteTitle, share.ddtNumbers.joinToString(", "),
                    share.taxableCents, vatShares[share.jobsiteId] ?: 0L, result.estimated, fingerprint, now)
            }
        }
    }
}
