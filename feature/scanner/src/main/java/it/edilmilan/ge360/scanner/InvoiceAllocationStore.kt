package it.edilmilan.ge360.scanner

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/**
 * Ripartizione confermata di una fattura sui cantieri: costo per cantiere (imponibile)
 * e IVA a credito per cantiere. NON e' un'uscita di cassa: i pagamenti della fattura
 * restano registrati a parte, cosi' lo stesso costo non viene contato due volte.
 */
class InvoiceAllocationStore(context: Context) : PreservingSQLiteOpenHelper(context, DB_NAME, DB_VERSION) {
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

    /** Sostituisce per intero la ripartizione della fattura. */
    internal fun confirm(invoice: ScannerDocument, result: MonthlyInvoiceAllocation.Result, now: Long = System.currentTimeMillis()): List<Row> {
        require(result.shares.isNotEmpty()) { "Nessuna ripartizione da confermare" }
        require(result.shares.none { it.jobsiteId.isBlank() }) { "Assegna un cantiere a tutti i DDT prima di confermare" }
        val rows = rows(invoice, result, now)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("invoice_allocation", "invoice_id=?", arrayOf(invoice.ge360Id))
            rows.forEach { insert(db, it) }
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

    private fun query(where: String? = null, arg: String? = null): List<Row> =
        readableDatabase.query("invoice_allocation", null, where, arg?.let { arrayOf(it) }, null, null, "confirmed_at DESC").use { c ->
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

    private fun insert(db: SQLiteDatabase, row: Row) {
        db.insertOrThrow("invoice_allocation", null, ContentValues().apply {
            put("invoice_id", row.invoiceId); put("jobsite_id", row.jobsiteId)
            put("jobsite_title", row.jobsiteTitle); put("ddt_numbers", row.ddtNumbers)
            put("taxable_cents", row.taxableCents); put("vat_cents", row.vatCents)
            put("estimated", if (row.estimated) 1 else 0)
            put("invoice_fingerprint", row.invoiceFingerprint); put("confirmed_at", row.confirmedAt)
        })
    }

    /** Ignore allocations invalidated by an edited or deleted invoice. */
    fun currentRows(documents: DocumentStore): List<Row> = query().groupBy { it.invoiceId }.flatMap { (id, rows) ->
        val invoice = documents.getByGe360Id(id) ?: return@flatMap emptyList()
        val fingerprint = DocumentReconciliation.fingerprint(invoice)
        if (rows.all { it.invoiceFingerprint == fingerprint }) rows else emptyList()
    }

    fun exportJson(): String = encode(query())

    /** Merge by invoice, never mix parts of two different confirmations. */
    fun restoreJson(json: String, replaceAll: Boolean): Int {
        val batches = decode(json).groupBy { it.invoiceId }
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (replaceAll) db.delete("invoice_allocation", null, null)
            var count = 0
            for ((id, batch) in batches) {
                if (!replaceAll && forInvoice(id).isNotEmpty()) continue
                batch.forEach { insert(db, it) }
                count += batch.size
            }
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        const val BACKUP_PATH = "modules/ripartizioni-v1.json"
        private const val SCHEMA = "ge360.invoice-allocation.v1"

        internal fun encode(rows: List<Row>): String {
            val array = JSONArray()
            rows.forEach { r ->
                array.put(JSONObject().put("invoice", r.invoiceId).put("jobsite", r.jobsiteId)
                    .put("title", r.jobsiteTitle).put("ddts", r.ddtNumbers)
                    .put("taxable", r.taxableCents).put("vat", r.vatCents).put("estimated", r.estimated)
                    .put("fingerprint", r.invoiceFingerprint).put("confirmed", r.confirmedAt))
            }
            return JSONObject().put("schema", SCHEMA).put("rows", array).toString()
        }

        fun decode(json: String): List<Row> {
            val root = JSONObject(json)
            require(root.getString("schema") == SCHEMA)
            val a = root.getJSONArray("rows")
            val keys = mutableSetOf<Pair<String, String>>()
            val versions = mutableMapOf<String, Pair<String, Long>>()
            return List(a.length()) { i ->
                val o = a.getJSONObject(i)
                fun number(key: String) = o.get(key).toString().toLong()
                val r = Row(o.getString("invoice"), o.getString("jobsite"), o.getString("title"),
                    o.getString("ddts"), number("taxable"), number("vat"), o.getBoolean("estimated"),
                    o.getString("fingerprint"), number("confirmed"))
                require(r.invoiceId.isNotBlank() && r.jobsiteId.isNotBlank() && keys.add(r.invoiceId to r.jobsiteId))
                require(r.invoiceFingerprint.matches(Regex("[a-f0-9]{64}")))
                val version = r.invoiceFingerprint to r.confirmedAt
                require(versions.getOrPut(r.invoiceId) { version } == version)
                r
            }
        }

        const val DB_NAME = "ge360_ripartizioni.db"
        const val DB_VERSION = 1

        /** L'IVA si divide con gli stessi pesi dell'imponibile, al centesimo. */
        internal fun rows(invoice: ScannerDocument, result: MonthlyInvoiceAllocation.Result, now: Long): List<Row> {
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
