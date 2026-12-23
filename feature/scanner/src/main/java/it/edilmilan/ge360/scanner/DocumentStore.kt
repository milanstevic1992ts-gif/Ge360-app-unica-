package it.edilmilan.ge360.scanner

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import it.edilmilan.ge360.core.common.db.atomicWrite
import it.edilmilan.ge360.core.common.db.requireSingleUpdate
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ScannerDocument(
    var id: Long = 0,
    var ge360Id: String = "",
    var type: String = "ALTRO",
    var documentDate: String = "",
    var documentNumber: String = "",
    var supplier: String = "",
    var category: String = "",
    var taxableAmount: Double? = null,
    var vatAmount: Double? = null,
    var totalAmount: Double? = null,
    var confidence: Double = 0.0,
    var ocrText: String = "",
    var pdfPath: String = "",
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var expenseGe360Id: String = "",
    var status: String = STATUS_REVIEWED,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var toolName: String = "",
    var toolType: String = "",
    var supplierVat: String = "",
    var ddtReconciliation: String = "",
    var warrantyYears: Int = 0
) {
    companion object {
        const val STATUS_REVIEWED = "REVIEWED"
        const val STATUS_EXPENSE_CREATED = "EXPENSE_CREATED"
        /** The operator said it has no cost of its own, for example a DDT already billed. */
        const val STATUS_NO_EXPENSE = "NO_EXPENSE"
        /** Invoice already paid whose cost is in the expenses of its DDT. */
        const val STATUS_INVOICE_PAID = "INVOICE_PAID"
    }
}

class DocumentStore(context: Context) : PreservingSQLiteOpenHelper(context, DB_NAME, DB_VERSION) {
    private val appContext = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE $TABLE(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ge360_id TEXT NOT NULL UNIQUE,
                type TEXT NOT NULL DEFAULT 'ALTRO',
                document_date TEXT NOT NULL DEFAULT '',
                document_number TEXT NOT NULL DEFAULT '',
                supplier TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                taxable_amount REAL,
                vat_amount REAL,
                total_amount REAL,
                confidence REAL NOT NULL DEFAULT 0,
                ocr_text TEXT NOT NULL DEFAULT '',
                pdf_path TEXT NOT NULL DEFAULT '',
                jobsite_id TEXT NOT NULL DEFAULT '',
                jobsite_code TEXT NOT NULL DEFAULT '',
                jobsite_title TEXT NOT NULL DEFAULT '',
                expense_ge360_id TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'REVIEWED',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                tool_name TEXT NOT NULL DEFAULT '',
                tool_type TEXT NOT NULL DEFAULT '',
                supplier_vat TEXT NOT NULL DEFAULT '',
                ddt_reconciliation TEXT NOT NULL DEFAULT '',
                warranty_years INTEGER NOT NULL DEFAULT 0
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_scanner_date ON $TABLE(document_date DESC, created_at DESC)")
        db.execSQL("CREATE INDEX idx_scanner_jobsite ON $TABLE(jobsite_id, created_at DESC)")
        db.execSQL("CREATE INDEX idx_scanner_supplier ON $TABLE(supplier)")
    }

    override fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN tool_name TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN tool_type TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) db.execSQL("ALTER TABLE $TABLE ADD COLUMN supplier_vat TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 4) db.execSQL("ALTER TABLE $TABLE ADD COLUMN ddt_reconciliation TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 5) db.execSQL("ALTER TABLE $TABLE ADD COLUMN warranty_years INTEGER NOT NULL DEFAULT 0")
    }

    /** Archivio generale: ogni documento esiste una sola volta e può anche essere associato a un cantiere. */
    fun list(query: String = ""): List<ScannerDocument> = queryRows(query = query)

    /** Vista cantiere dello stesso archivio generale: nessuna copia fisica o record duplicato. */
    fun forJobsite(jobsiteId: String, query: String = ""): List<ScannerDocument> {
        if (jobsiteId.isBlank()) return emptyList()
        return queryRows(jobsiteId = jobsiteId, query = query)
    }

    fun get(id: Long): ScannerDocument? {
        readableDatabase.query(TABLE, null, "id=?", arrayOf(id.toString()), null, null, null, "1").use { c ->
            return if (c.moveToFirst()) fromCursor(c) else null
        }
    }

    fun getByGe360Id(ge360Id: String): ScannerDocument? {
        if (ge360Id.isBlank()) return null
        readableDatabase.query(TABLE, null, "ge360_id=?", arrayOf(ge360Id), null, null, null, "1").use { c ->
            return if (c.moveToFirst()) fromCursor(c) else null
        }
    }

    /**
     * Salvataggio canonico: ge360Id identifica il documento in modo stabile.
     * Se lo stesso documento arriva da un'altra vista (cantiere/archivio globale/restore), aggiorniamo il record esistente.
     * Per i FIR, il PDF multipagina viene anche riconciliato con FirStore tramite numero formulario + cantiere.
     */
    fun save(record: ScannerDocument, reconcileFir: Boolean = false, restoreDocumentLinks: Boolean = false,
             expected: ScannerDocument? = null): Long = writableDatabase.atomicWrite {
        val current = if (record.id > 0) get(record.id) else getByGe360Id(record.ge360Id)
        DocumentAuditPolicy.checkWrite(current,record,expected)
        val now = maxOf(System.currentTimeMillis(), (current?.updatedAt ?: 0L) + 1L)
        if (record.ge360Id.isBlank()) record.ge360Id = UUID.randomUUID().toString()
        val existing = if (record.id <= 0) current else null
        if (existing != null) {
            record.id = existing.id
            if (record.createdAt <= 0) record.createdAt = existing.createdAt
        }
        if (record.createdAt <= 0) record.createdAt = now
        record.updatedAt = now
        val values = toValues(record)
        // Ordinary editors must not erase a reconciliation committed after they were opened.
        // Only the explicit restore path or the transaction below can write the association.
        if (!restoreDocumentLinks) values.remove("ddt_reconciliation")
        val savedId = if (record.id > 0) {
            requireSingleUpdate(writableDatabase.update(TABLE, values, "id=? AND ge360_id=?",
                arrayOf(record.id.toString(),record.ge360Id)))
            record.id
        } else {
            writableDatabase.insertOrThrow(TABLE, null, values).also { record.id = it }
        }

        // Structured FIR is reviewed explicitly in FirActivity; preserve legacy opt-in signature
        // without allowing background OCR to overwrite confirmed register values.
        if (reconcileFir) syncStructuredFir(record)
        savedId
    }

    private fun syncStructuredFir(record: ScannerDocument) {
        if (!record.type.equals("FIR", ignoreCase = true)) return
        if (record.jobsiteId.isBlank() || record.ocrText.isBlank()) return
        val classification = DocumentClassificationEngine.classify(record.ocrText)
        if (classification.state != DocumentClassificationEngine.State.RECOGNIZED || classification.type != "FIR") return
        val ocr = FirOcrClassifier.detect(record.ocrText) ?: return
        // A corrected number must not attach weights to a different FIR silently.
        val confirmed = record.documentNumber.filter(Char::isLetterOrDigit).uppercase(java.util.Locale.ROOT)
        val extracted = ocr.number.orEmpty().filter(Char::isLetterOrDigit).uppercase(java.util.Locale.ROOT)
        if (confirmed.isBlank() || extracted.isBlank() || confirmed != extracted) return
        runCatching {
            FirStore(appContext).use { firStore ->
                firStore.mergeFromScannerDocument(record, ocr)
            }
        }
    }

    /** Replace a confirmed set atomically; any other invoice owning a DDT blocks the operation. */
    internal fun confirmDdtLinks(expected: ScannerDocument, selected: List<ScannerDocument>,
                                 accepted: DocumentReconciliation.Accepted? = null) = writableDatabase.atomicWrite {
        val all = list()
        val current = all.singleOrNull { it.ge360Id == expected.ge360Id } ?: error("Fattura non disponibile")
        require(current.type == "FATTURA" && current.ddtReconciliation == expected.ddtReconciliation &&
            DocumentReconciliation.fingerprint(current) == DocumentReconciliation.fingerprint(expected)) {
            "Fattura cambiata: aggiorna la schermata"
        }
        require(selected.isNotEmpty() && selected.size <= DocumentReconciliation.MAX_DDTS)
        // The type was confirmed by the operator: a poor OCR must not stop the check, a credit note must.
        require(!DocumentClassificationEngine.classify(current.ocrText).creditNote) { "È una nota di credito: non si quadra con i DDT" }
        require(File(current.pdfPath).isFile) { "PDF della fattura non disponibile" }
        require(!DocumentReconciliation.duplicates(all,current)) { "Questa fattura è archiviata due volte" }
        val fresh = selected.map { old ->
            val d = all.singleOrNull { it.ge360Id == old.ge360Id } ?: error("DDT non disponibile")
            require(DocumentReconciliation.fingerprint(d) == DocumentReconciliation.fingerprint(old) &&
                DocumentReconciliation.compatible(current,d)) { "DDT ${old.documentNumber}: cambiato o di un altro fornitore" }
            require(!DocumentReconciliation.duplicates(all,d)) { "DDT ${old.documentNumber}: archiviato due volte" }
            require(DocumentReconciliation.owners(all,d.ge360Id).all { it.ge360Id == current.ge360Id }) {
                "DDT già collegato ad altra fattura"
            }
            d
        }
        val encoded = DocumentReconciliation.encode(current,fresh,accepted)
        requireSingleUpdate(writableDatabase.update(TABLE,ContentValues().apply {
            put("ddt_reconciliation",encoded); put("updated_at",System.currentTimeMillis())
        },"id=?",arrayOf(current.id.toString())))
    }

    /** Clearing references does not touch the PDF, deliveries, inventory or finance. */
    fun clearDdtLinks(expected: ScannerDocument) = writableDatabase.atomicWrite {
        val current = getByGe360Id(expected.ge360Id) ?: error("Documento non disponibile")
        require(current.ddtReconciliation == expected.ddtReconciliation) { "Collegamenti cambiati: aggiorna" }
        requireSingleUpdate(writableDatabase.update(TABLE,ContentValues().apply {
            put("ddt_reconciliation",""); put("updated_at",System.currentTimeMillis())
        },"id=?",arrayOf(current.id.toString())))
    }

    /** User deletion must not strand links; legacy restore deletion remains separate. */
    fun deleteUnlinked(expected: ScannerDocument) = writableDatabase.atomicWrite {
        val current = getByGe360Id(expected.ge360Id) ?: error("Documento non disponibile")
        require(current == expected) { "Documento cambiato: riapri la scheda" }
        require(current.ddtReconciliation.isBlank() && DocumentReconciliation.owners(list(),current.ge360Id).isEmpty()) {
            "Scollega prima fattura e DDT dalla riconciliazione"
        }
        requireSingleUpdate(writableDatabase.delete(TABLE,"id=?",arrayOf(current.id.toString())))
    }

    fun delete(id: Long) {
        writableDatabase.delete(TABLE, "id=?", arrayOf(id.toString()))
    }

    fun markExpenseCreated(id: Long, expenseGe360Id: String) {
        requireSingleUpdate(writableDatabase.update(TABLE, ContentValues().apply {
            put("expense_ge360_id", expenseGe360Id)
            put("status", ScannerDocument.STATUS_EXPENSE_CREATED)
            put("updated_at", System.currentTimeMillis())
        }, "id=?", arrayOf(id.toString())))
    }

    fun markInvoicePaid(ge360Id: String, paid: Boolean) {
        requireSingleUpdate(writableDatabase.update(TABLE, ContentValues().apply {
            put("status", if (paid) ScannerDocument.STATUS_INVOICE_PAID else ScannerDocument.STATUS_REVIEWED)
            put("updated_at", System.currentTimeMillis())
        }, "ge360_id=? AND type='FATTURA'", arrayOf(ge360Id)))
    }

    fun markWithoutExpense(ge360Id: String, without: Boolean) {
        requireSingleUpdate(writableDatabase.update(TABLE, ContentValues().apply {
            put("status", if (without) ScannerDocument.STATUS_NO_EXPENSE else ScannerDocument.STATUS_REVIEWED)
            put("expense_ge360_id", "")
            put("updated_at", System.currentTimeMillis())
        }, "ge360_id=?", arrayOf(ge360Id)))
    }

    /** User deletion never removes a shared file; only managed paths may be deleted. */
    fun removeUnreferencedPdf(path: String): Boolean {
        if(path.isBlank()) return true
        val file=File(path).canonicalFile
        val managed= listOf(File(appContext.filesDir,"scanner"),ToolWarrantyArchive.root(appContext))
            .any { file.path.startsWith(it.canonicalPath+File.separator) }
        if(!managed || list().any { DocumentAuditPolicy.samePath(it.pdfPath,path) }) return false
        return !file.exists() || file.delete()
    }

    fun exportJson(): String {
        val root = JSONObject()
        root.put("schema", "ge360.scanner.v1")
        root.put("exported_at", System.currentTimeMillis())
        val arr = JSONArray()
        list().forEach { d ->
            arr.put(JSONObject().apply {
                put("ge360_id", d.ge360Id)
                put("type", d.type)
                put("document_date", d.documentDate)
                put("document_number", d.documentNumber)
                put("supplier", d.supplier)
                put("supplier_vat", d.supplierVat)
                put("ddt_reconciliation", d.ddtReconciliation)
                put("category", d.category)
                if (d.taxableAmount != null) put("taxable_amount", d.taxableAmount)
                if (d.vatAmount != null) put("vat_amount", d.vatAmount)
                if (d.totalAmount != null) put("total_amount", d.totalAmount)
                put("confidence", d.confidence)
                put("ocr_text", d.ocrText)
                put("pdf_path", d.pdfPath)
                put("jobsite_id", d.jobsiteId)
                put("jobsite_code", d.jobsiteCode)
                put("jobsite_title", d.jobsiteTitle)
                put("expense_ge360_id", d.expenseGe360Id)
                put("status", d.status)
                put("created_at", d.createdAt)
                put("updated_at", d.updatedAt)
                put("tool_name", d.toolName)
                put("tool_type", d.toolType)
                put("warranty_years", d.warrantyYears)
            })
        }
        root.put("documents", arr)
        return root.toString(2)
    }

    internal fun warranties() = queryRows(warrantiesOnly = true)

    private fun queryRows(jobsiteId: String = "", query: String = "", warrantiesOnly: Boolean = false): List<ScannerDocument> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (warrantiesOnly) {
            clauses += "type = ? COLLATE NOCASE"
            args += ToolWarrantyArchive.DOCUMENT_TYPE
        }
        if (jobsiteId.isNotBlank()) {
            clauses += "jobsite_id=?"
            args += jobsiteId
        }
        val q = query.trim()
        if (q.isNotBlank()) {
            val like = "%$q%"
            clauses += "(supplier LIKE ? OR document_number LIKE ? OR document_date LIKE ? OR type LIKE ? OR category LIKE ? OR jobsite_code LIKE ? OR jobsite_title LIKE ? OR ocr_text LIKE ? OR tool_name LIKE ? OR tool_type LIKE ? OR supplier_vat LIKE ?)"
            repeat(11) { args += like }
        }
        val where = clauses.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
        val out = mutableListOf<ScannerDocument>()
        readableDatabase.query(
            TABLE,
            null,
            where,
            args.takeIf { it.isNotEmpty() }?.toTypedArray(),
            null,
            null,
            "created_at DESC, id DESC"
        ).use { c -> while (c.moveToNext()) out += fromCursor(c) }
        return out
    }

    private fun toValues(d: ScannerDocument) = ContentValues().apply {
        put("ge360_id", d.ge360Id)
        put("type", d.type)
        put("document_date", d.documentDate)
        put("document_number", d.documentNumber)
        put("supplier", d.supplier)
        put("supplier_vat", d.supplierVat)
        put("ddt_reconciliation", d.ddtReconciliation)
        put("category", d.category)
        if (d.taxableAmount == null) putNull("taxable_amount") else put("taxable_amount", d.taxableAmount)
        if (d.vatAmount == null) putNull("vat_amount") else put("vat_amount", d.vatAmount)
        if (d.totalAmount == null) putNull("total_amount") else put("total_amount", d.totalAmount)
        put("confidence", d.confidence)
        put("ocr_text", d.ocrText)
        put("pdf_path", d.pdfPath)
        put("jobsite_id", d.jobsiteId)
        put("jobsite_code", d.jobsiteCode)
        put("jobsite_title", d.jobsiteTitle)
        put("expense_ge360_id", d.expenseGe360Id)
        put("status", d.status)
        put("created_at", d.createdAt)
        put("updated_at", d.updatedAt)
        put("tool_name", d.toolName)
        put("tool_type", d.toolType)
        put("warranty_years", d.warrantyYears)
    }

    private fun fromCursor(c: Cursor) = ScannerDocument(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
        type = c.getString(c.getColumnIndexOrThrow("type")),
        documentDate = c.getString(c.getColumnIndexOrThrow("document_date")),
        documentNumber = c.getString(c.getColumnIndexOrThrow("document_number")),
        supplier = c.getString(c.getColumnIndexOrThrow("supplier")),
        category = c.getString(c.getColumnIndexOrThrow("category")),
        taxableAmount = c.nullableDouble("taxable_amount"),
        vatAmount = c.nullableDouble("vat_amount"),
        totalAmount = c.nullableDouble("total_amount"),
        confidence = c.getDouble(c.getColumnIndexOrThrow("confidence")),
        ocrText = c.getString(c.getColumnIndexOrThrow("ocr_text")),
        pdfPath = c.getString(c.getColumnIndexOrThrow("pdf_path")),
        jobsiteId = c.getString(c.getColumnIndexOrThrow("jobsite_id")),
        jobsiteCode = c.getString(c.getColumnIndexOrThrow("jobsite_code")),
        jobsiteTitle = c.getString(c.getColumnIndexOrThrow("jobsite_title")),
        expenseGe360Id = c.getString(c.getColumnIndexOrThrow("expense_ge360_id")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
        toolName = c.getString(c.getColumnIndexOrThrow("tool_name")),
        warrantyYears = c.getInt(c.getColumnIndexOrThrow("warranty_years")),
        toolType = c.getString(c.getColumnIndexOrThrow("tool_type")),
        supplierVat = c.getString(c.getColumnIndexOrThrow("supplier_vat")),
        ddtReconciliation = c.getString(c.getColumnIndexOrThrow("ddt_reconciliation"))
    )

    private fun Cursor.nullableDouble(name: String): Double? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getDouble(index)
    }

    companion object {
        private const val TABLE = "scanner_documents"
        private const val DB_NAME = "ge360_scanner.db"
        private const val DB_VERSION = 5
    }
}
