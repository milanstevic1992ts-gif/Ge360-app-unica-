package it.edilmilan.ge360.spese

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import it.edilmilan.ge360.core.common.db.atomicWrite
import it.edilmilan.ge360.core.common.db.requireSingleUpdate
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.MoneyInput
import it.edilmilan.ge360.core.common.economy.ExpenseControlPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

enum class FinanceType { INCOME, EXPENSE }
enum class FinanceScope { PRIVATE, BUSINESS }
/**
 * Stato della sincronizzazione di un movimento verso Firefly.
 *
 * [UNCERTAIN] esiste perche' "non ho ricevuto risposta" non e' la stessa cosa
 * di "e' andata male": se la richiesta di creazione e' partita e la risposta si
 * e' persa, la transazione su Firefly puo' esistere comunque. Trattare quel
 * caso come [ERROR] e ritentarlo in automatico e' esattamente come nascevano i
 * movimenti doppi.
 */
enum class FireflySyncStatus { PENDING, SYNCED, ERROR, UNCERTAIN }

data class FinanceRecord(
    var id: Long = 0,
    var ge360Id: String = "",
    var type: FinanceType = FinanceType.EXPENSE,
    var amount: Double = 0.0,
    var category: String = "Altro",
    var note: String = "",
    var date: String = "",
    var scope: FinanceScope = FinanceScope.BUSINESS,
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var fireflyId: String = "",
    var fireflyStatus: FireflySyncStatus = FireflySyncStatus.PENDING,
    var fireflyLastError: String = "",
    var fireflySyncedAt: Long = 0,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
)

data class JobsiteFinanceSummary(
    val income: Double,
    val expense: Double,
    val balance: Double,
    val movements: Int
)

/**
 * Totali di un mese, divisi per tipo e ambito.
 *
 * Prima la dashboard caricava in memoria TUTTI i movimenti di sempre e poi li
 * filtrava in Kotlin per tenere il mese corrente, a ogni refresh e a ogni
 * carattere digitato nella ricerca. Qui i totali li fa SQLite con una query
 * sola.
 */
data class MonthFinanceSummary(
    val income: Double = 0.0,
    val expense: Double = 0.0,
    val businessIncome: Double = 0.0,
    val businessExpense: Double = 0.0,
    val privateIncome: Double = 0.0,
    val privateExpense: Double = 0.0
) {
    val balance: Double get() = income - expense
    val businessBalance: Double get() = businessIncome - businessExpense
    val privateBalance: Double get() = privateIncome - privateExpense
}

class PossibleDuplicateExpense(val count: Int) :
    IllegalStateException("$count possibili duplicati: verifica prima di registrare")

class FinanceStore(context: Context) : PreservingSQLiteOpenHelper(context, DB_NAME, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE $TABLE (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ge360_id TEXT NOT NULL UNIQUE,
                type TEXT NOT NULL,
                amount REAL NOT NULL,
                category TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                date TEXT NOT NULL,
                scope TEXT NOT NULL,
                jobsite_id TEXT NOT NULL DEFAULT '',
                jobsite_code TEXT NOT NULL DEFAULT '',
                jobsite_title TEXT NOT NULL DEFAULT '',
                firefly_id TEXT NOT NULL DEFAULT '',
                firefly_status TEXT NOT NULL DEFAULT 'PENDING',
                firefly_last_error TEXT NOT NULL DEFAULT '',
                firefly_synced_at INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_finance_date ON $TABLE(date DESC, id DESC)")
        db.execSQL("CREATE INDEX idx_finance_scope ON $TABLE(scope, date DESC)")
        db.execSQL("CREATE INDEX idx_finance_jobsite ON $TABLE(jobsite_id, date DESC)")
        db.execSQL("CREATE INDEX idx_finance_category ON $TABLE(category)")
        createAudit(db)
    }

    override fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN firefly_id TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN firefly_status TEXT NOT NULL DEFAULT 'PENDING'")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN firefly_last_error TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN firefly_synced_at INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) createAudit(db)
    }

    private fun createAudit(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS finance_audit(
            event_uuid TEXT PRIMARY KEY NOT NULL, finance_uuid TEXT NOT NULL,
            event_type TEXT NOT NULL, reason TEXT NOT NULL, created_at INTEGER NOT NULL,
            before_json TEXT NOT NULL, after_json TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_finance_audit_record ON finance_audit(finance_uuid, created_at)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS finance_compensation_guard(
            finance_uuid TEXT PRIMARY KEY NOT NULL, payment_uuid TEXT NOT NULL UNIQUE,
            created_at INTEGER NOT NULL)""")
    }

    data class CompensationGuard(val financeUuid: String, val paymentUuid: String, val createdAt: Long)
    fun compensationGuards(): List<CompensationGuard> {
        val out = mutableListOf<CompensationGuard>()
        readableDatabase.query("finance_compensation_guard",null,null,null,null,null,"finance_uuid").use { c ->
            while(c.moveToNext()) out += CompensationGuard(c.getString(0),c.getString(1),c.getLong(2))
        }
        return out
    }

    private fun guarded(uuid: String): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM finance_compensation_guard WHERE finance_uuid=?",arrayOf(uuid)).use { it.moveToFirst() }

    /** Freeze current expense before the independent ledger commits its link.
     * Failure after this commit is conservative: guard remains for the same
     * payment, and retry is idempotent. No auto-unlock or new expense. */
    fun protectCompensationLink(expected: FinanceRecord, paymentUuid: String) = writableDatabase.atomicWrite {
        require(paymentUuid.isNotBlank())
        val actual = getByGe360Id(expected.ge360Id) ?: error("Movimento Spese non disponibile")
        require(actual.type == FinanceType.EXPENSE && actual.scope == FinanceScope.BUSINESS &&
            actual.amount.isFinite() && actual.amount > 0) { "Movimento non riconciliabile" }
        require(actual.type == expected.type && actual.scope == expected.scope &&
            actual.amount == expected.amount && actual.date == expected.date &&
            actual.jobsiteId == expected.jobsiteId && actual.updatedAt == expected.updatedAt) {
            "Movimento cambiato durante il collegamento"
        }
        val current = compensationGuards().singleOrNull { it.financeUuid == actual.ge360Id }
        if (current != null) require(current.paymentUuid == paymentUuid) { "Uscita già riservata a un altro pagamento" }
        else writableDatabase.insertOrThrow("finance_compensation_guard",null,ContentValues().apply {
            put("finance_uuid",actual.ge360Id); put("payment_uuid",paymentUuid); put("created_at",System.currentTimeMillis())
        })
    }

    private fun audit(db: SQLiteDatabase, before: FinanceRecord?, after: FinanceRecord?,
                      type: String, reason: String) {
        db.insertOrThrow("finance_audit", null, ContentValues().apply {
            put("event_uuid", UUID.randomUUID().toString())
            put("finance_uuid", (after ?: requireNotNull(before)).ge360Id)
            put("event_type", type); put("reason", reason); put("created_at", System.currentTimeMillis())
            put("before_json", before?.let { toJson(it).toString() }.orEmpty())
            put("after_json", after?.let { toJson(it).toString() }.orEmpty())
        })
    }

    data class AuditEvent(val uuid: String, val financeUuid: String, val type: String, val reason: String,
                          val createdAt: Long, val before: String, val after: String)
    fun auditHistory(financeUuid: String? = null): List<AuditEvent> {
        val out = mutableListOf<AuditEvent>()
        readableDatabase.query("finance_audit", null, financeUuid?.let { "finance_uuid=?" },
            financeUuid?.let { arrayOf(it) }, null, null, "created_at DESC, rowid DESC").use { c ->
            while (c.moveToNext()) out += AuditEvent(c.getString(0), c.getString(1), c.getString(2),
                c.getString(3), c.getLong(4), c.getString(5), c.getString(6))
        }
        return out
    }

    private fun key(r: FinanceRecord) = ExpenseControlPolicy.Key(r.type.name, r.scope.name, r.date,
        EconomicEngine.cents(r.amount), r.category.trim().ifBlank { "Altro" }.lowercase(Locale.ROOT), r.jobsiteId.trim())

    fun all(): List<FinanceRecord> = queryInternal(null, null)

    /** Everything from [day] on, for trends that need more than the month on screen. */
    fun since(day: java.time.LocalDate): List<FinanceRecord> = queryInternal("date>=?", arrayOf(day.toString()))

    fun businessBetween(start: java.time.LocalDate, end: java.time.LocalDate): List<FinanceRecord> {
        require(!end.isBefore(start))
        return queryInternal("scope=? AND date>=? AND date<=?", arrayOf(FinanceScope.BUSINESS.name,start.toString(),end.toString()))
    }

    /** [month] as yyyy-MM; blank for every month. */
    fun search(query: String = "", filter: String = "Tutti", jobsiteId: String = "", month: String = ""): List<FinanceRecord> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (jobsiteId.isNotBlank()) {
            clauses += "jobsite_id=? AND scope=?"
            args += jobsiteId
            args += FinanceScope.BUSINESS.name
        }
        if (month.isNotBlank()) {
            clauses += "date LIKE ?"
            args += "$month%"
        }
        val q = query.trim()
        if (q.isNotEmpty()) {
            val like = "%" + ExpenseSearch.escape(q) + "%"
            val options = mutableListOf("category", "note", "jobsite_code", "jobsite_title", "date")
                .map { "$it LIKE ? ESCAPE '\\'" }.toMutableList()
            repeat(5) { args += like }
            ExpenseSearch.datePattern(q)?.let { options += "date LIKE ?"; args += it }
            MoneyInput.cents(q)?.let { options += "ABS(amount*100-?)<0.5"; args += it.toString() }
            clauses += options.joinToString(" OR ", "(", ")")
        }
        when (filter) {
            "Azienda" -> { clauses += "scope=?"; args += FinanceScope.BUSINESS.name }
            "Privato" -> { clauses += "scope=?"; args += FinanceScope.PRIVATE.name }
            "Entrate" -> { clauses += "type=?"; args += FinanceType.INCOME.name }
            "Uscite" -> { clauses += "type=?"; args += FinanceType.EXPENSE.name }
            "Uscite azienda" -> {
                clauses += "type=?"; args += FinanceType.EXPENSE.name
                clauses += "scope=?"; args += FinanceScope.BUSINESS.name
            }
            "Uscite private" -> {
                clauses += "type=?"; args += FinanceType.EXPENSE.name
                clauses += "scope=?"; args += FinanceScope.PRIVATE.name
            }
            "Entrate azienda" -> {
                clauses += "type=?"; args += FinanceType.INCOME.name
                clauses += "scope=?"; args += FinanceScope.BUSINESS.name
            }
            "Entrate private" -> {
                clauses += "type=?"; args += FinanceType.INCOME.name
                clauses += "scope=?"; args += FinanceScope.PRIVATE.name
            }
            "Con cantiere" -> clauses += "jobsite_id<>''"
        }
        return queryInternal(
            clauses.takeIf { it.isNotEmpty() }?.joinToString(" AND "),
            args.takeIf { it.isNotEmpty() }?.toTypedArray()
        )
    }

    fun get(id: Long): FinanceRecord? {
        readableDatabase.query(TABLE, null, "id=?", arrayOf(id.toString()), null, null, null, "1").use { c ->
            return if (c.moveToFirst()) fromCursor(c) else null
        }
    }

    fun getByGe360Id(ge360Id: String): FinanceRecord? {
        if (ge360Id.isBlank()) return null
        readableDatabase.query(TABLE, null, "ge360_id=?", arrayOf(ge360Id), null, null, null, "1").use { c ->
            return if (c.moveToFirst()) fromCursor(c) else null
        }
    }

    /** How many recorded movements look the same as a new one. */
    fun possibleDuplicates(record: FinanceRecord): Int = queryInternal("date=? AND scope=? AND type=?",
        arrayOf(record.date, record.scope.name, record.type.name))
        .count { it.ge360Id != record.ge360Id && ExpenseControlPolicy.possibleDuplicate(key(it), key(record)) }

    fun save(record: FinanceRecord, duplicateReason: String? = null): Long =
        saveInternal(record, duplicateReason, false)

    private fun saveInternal(record: FinanceRecord, duplicateReason: String?, invoiceLinkChange: Boolean): Long = writableDatabase.atomicWrite {
        val db = writableDatabase
        val previous = if (record.id > 0) get(record.id) ?: error("Movimento non più presente") else null
        require(previous == null || (previous.ge360Id == record.ge360Id && previous.updatedAt == record.updatedAt)) {
            "Movimento cambiato: riapri la modifica"
        }
        require(record.amount.isFinite() && record.amount > 0 &&
            EconomicEngine.euroDouble(EconomicEngine.cents(record.amount)) == record.amount) {
            "Importo positivo con massimo due decimali richiesto"
        }
        java.time.LocalDate.parse(record.date)
        if (record.scope == FinanceScope.PRIVATE) {
            record.jobsiteId = ""; record.jobsiteCode = ""; record.jobsiteTitle = ""
        }
        if (previous != null) {
            require(!ExpenseControlPolicy.generatedCompensation(previous.ge360Id) && !guarded(previous.ge360Id)) {
                "Movimento generato da Compensi: rettifica dal registro dedicato"
            }
        }
        if (!invoiceLinkChange && (InvoicePaymentLink.hasMarker(record.note) ||
                previous?.let { InvoicePaymentLink.hasMarker(it.note) } == true)) {
            require(previous != null && InvoicePaymentLink.refs(previous.note).isNotEmpty() &&
                InvoicePaymentLink.refs(previous.note) == InvoicePaymentLink.refs(record.note) &&
                record.note.split("[GE360-INVOICE:").size == previous.note.split("[GE360-INVOICE:").size &&
                previous.type == record.type && previous.scope == record.scope &&
                previous.amount == record.amount && previous.date == record.date && previous.jobsiteId == record.jobsiteId) {
                "Pagamento fattura collegato: scollega dalla scheda fattura prima di modificare"
            }
        }
        val changedKey = previous == null || key(previous) != key(record)
        val matches = if (!changedKey) 0 else queryInternal("date=? AND scope=? AND type=?",
            arrayOf(record.date, record.scope.name, record.type.name))
            .count { it.id != record.id && ExpenseControlPolicy.possibleDuplicate(key(it), key(record)) }
        if (matches > 0 && !ExpenseControlPolicy.validOverride(duplicateReason)) throw PossibleDuplicateExpense(matches)
        val now = maxOf(System.currentTimeMillis(), (previous?.updatedAt ?: 0L) + 1)
        if (record.ge360Id.isBlank()) record.ge360Id = UUID.randomUUID().toString()
        // A payment or a receipt deleted by mistake keeps its identifier: it may be recorded again.
        require(previous != null || auditHistory(record.ge360Id).firstOrNull().let { it == null || it.type == "DELETE" }) {
            "UUID storico già utilizzato"
        }
        val persisted = record.copy(createdAt = previous?.createdAt ?: record.createdAt.takeIf { it > 0 } ?: now,
            updatedAt = now, fireflyStatus = FireflySyncStatus.PENDING, fireflyLastError = "",
            fireflyId = previous?.fireflyId ?: record.fireflyId,
            fireflySyncedAt = previous?.fireflySyncedAt ?: record.fireflySyncedAt)
        // Do not reset ambiguous remote creates into retryable status.
        require(previous?.fireflyStatus != FireflySyncStatus.UNCERTAIN) {
            "Esito Firefly incerto: riconcilia prima della modifica"
        }
        val values = toValues(persisted)
        val id = if (previous != null) {
            requireSingleUpdate(db.update(TABLE, values, "id=? AND updated_at=?",
                arrayOf(previous.id.toString(), previous.updatedAt.toString())))
            previous.id
        } else db.insertOrThrow(TABLE, null, values)
        persisted.id = id
        audit(db, previous, persisted, if (previous == null) "CREATE" else "UPDATE",
            if (matches > 0) "Duplicato verificato: ${duplicateReason!!.trim()}" else "Registrazione operatore")
        record.id = id; record.updatedAt = now; record.createdAt = persisted.createdAt
        record.fireflyStatus = persisted.fireflyStatus; record.fireflyLastError = ""
        record.fireflyId = persisted.fireflyId; record.fireflySyncedAt = persisted.fireflySyncedAt
        id
    }

    /** Categories by how often they were used since [from] (yyyy-MM-dd), most used first. */
    fun categoryUsage(type: FinanceType, scope: FinanceScope, from: String): List<String> = readableDatabase.rawQuery(
        "SELECT category FROM $TABLE WHERE type=? AND scope=? AND date>=? GROUP BY category ORDER BY COUNT(*) DESC, category",
        arrayOf(type.name, scope.name, from)).use { c ->
        val out = mutableListOf<String>()
        while (c.moveToNext()) out += c.getString(0)
        out
    }

    /** True when only the module that created the movement may change it. */
    fun managedElsewhere(record: FinanceRecord): Boolean =
        ExpenseControlPolicy.generatedCompensation(record.ge360Id) || guarded(record.ge360Id)

    /** Records one payment of an invoice and links it, or does neither. */
    fun payInvoice(record: FinanceRecord, ref: InvoicePaymentLink.Ref, totalCents: Long,
                   duplicateReason: String? = null): Unit = writableDatabase.atomicWrite {
        save(record, duplicateReason)
        linkInvoicePayment(record.ge360Id, ref, totalCents, record.jobsiteId, record.updatedAt)
    }

    /** Attach a confirmed existing expense, never insert a new one. */
    fun linkInvoicePayment(recordId: String, ref: InvoicePaymentLink.Ref, totalCents: Long,
                           site: String, expectedUpdatedAt: Long) = writableDatabase.atomicWrite {
        val current = getByGe360Id(recordId) ?: error("Pagamento non disponibile")
        require(current.updatedAt == expectedUpdatedAt && InvoicePaymentLink.eligible(current, site)) {
            "Pagamento cambiato o non valido"
        }
        require(!InvoicePaymentLink.hasMarker(current.note) && !guarded(current.ge360Id)) {
            "Movimento già collegato o protetto"
        }
        val existing = InvoicePaymentLink.linked(search("[GE360-INVOICE:", FILTER_ALL), ref)
        val balance = InvoicePaymentLink.balance(totalCents, existing, ref, site)
        require(EconomicEngine.cents(current.amount) <= balance.remaining) { "Pagamento superiore al residuo" }
        current.note = listOf(current.note.trimEnd(), ref.marker()).filter { it.isNotBlank() }.joinToString("\n")
        saveInternal(current, null, true)
    }

    /** Unlink changes only reference metadata; the payment stays in Spese. */
    fun unlinkInvoicePayment(recordId: String, ref: InvoicePaymentLink.Ref, expectedUpdatedAt: Long) =
        writableDatabase.atomicWrite {
            val current = getByGe360Id(recordId) ?: error("Pagamento non disponibile")
            require(current.updatedAt == expectedUpdatedAt && InvoicePaymentLink.refs(current.note) == listOf(ref)) {
                "Collegamento cambiato: riapri la fattura"
            }
            current.note = current.note.lines().filterNot { it == ref.marker() }.joinToString("\n").trimEnd()
            saveInternal(current, null, true)
        }

    fun delete(id: Long) = writableDatabase.atomicWrite {
        val current = get(id) ?: return@atomicWrite
        require(!ExpenseControlPolicy.generatedCompensation(current.ge360Id) && !guarded(current.ge360Id) &&
            current.fireflyStatus != FireflySyncStatus.UNCERTAIN) {
            "Movimento protetto: riconcilia prima della cancellazione"
        }
        require(!InvoicePaymentLink.hasMarker(current.note)) { "Scollega prima il pagamento dalla fattura" }
        audit(writableDatabase, current, null, "DELETE", "Eliminazione confermata")
        requireSingleUpdate(writableDatabase.delete(TABLE, "id=?", arrayOf(id.toString())))
    }

    /** Removes the expense generated by a Compensi payment, after that payment has been reversed there.
     * The audit history keeps it. Repeating the call is harmless. */
    fun deleteReversedCompensation(paymentUuid: String) = writableDatabase.atomicWrite {
        require(paymentUuid.isNotBlank())
        val uuid = ExpenseControlPolicy.COMPENSATION_PREFIX + paymentUuid
        val current = getByGe360Id(uuid) ?: return@atomicWrite
        require(current.fireflyStatus != FireflySyncStatus.UNCERTAIN) { "Esito Firefly incerto: riconcilia prima di annullare" }
        require(!InvoicePaymentLink.hasMarker(current.note)) { "Scollega prima il pagamento dalla fattura" }
        audit(writableDatabase, current, null, "DELETE", "Pagamento stornato in Compensi")
        writableDatabase.delete("finance_compensation_guard", "finance_uuid=? AND payment_uuid=?", arrayOf(uuid, paymentUuid))
        requireSingleUpdate(writableDatabase.delete(TABLE, "ge360_id=?", arrayOf(uuid)))
    }

    /** [sentUpdatedAt] is the version that was sent: a movement corrected meanwhile must be sent again. */
    fun markFireflySynced(ge360Id: String, fireflyId: String, sentUpdatedAt: Long): Unit = writableDatabase.atomicWrite {
        if (ge360Id.isBlank() || fireflyId.isBlank()) return@atomicWrite
        writableDatabase.update(TABLE, ContentValues().apply {
            put("firefly_id", fireflyId.trim())
            put("firefly_last_error", "")
            put("firefly_synced_at", System.currentTimeMillis())
        }, "ge360_id=?", arrayOf(ge360Id.trim()))
        writableDatabase.update(TABLE, ContentValues().apply { put("firefly_status", FireflySyncStatus.SYNCED.name) },
            "ge360_id=? AND updated_at=?", arrayOf(ge360Id.trim(), sentUpdatedAt.toString()))
        writableDatabase.update(TABLE, ContentValues().apply { put("firefly_status", FireflySyncStatus.PENDING.name) },
            "ge360_id=? AND updated_at<>?", arrayOf(ge360Id.trim(), sentUpdatedAt.toString()))
        Unit
    }

    /** The operator checked Firefly and the movement is not there: it can be edited and sent again.
     * A blank identifier releases every movement waiting for that check. */
    fun releaseUncertain(ge360Id: String = ""): Int = writableDatabase.update(TABLE, ContentValues().apply {
        put("firefly_status", FireflySyncStatus.PENDING.name)
        put("firefly_last_error", "")
    }, "firefly_status=?" + if (ge360Id.isBlank()) "" else " AND ge360_id=?",
        if (ge360Id.isBlank()) arrayOf(FireflySyncStatus.UNCERTAIN.name) else arrayOf(FireflySyncStatus.UNCERTAIN.name, ge360Id))

    fun uncertainCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE WHERE firefly_status=?",
        arrayOf(FireflySyncStatus.UNCERTAIN.name)).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun markFireflyError(ge360Id: String, message: String) {
        if (ge360Id.isBlank()) return
        val values = ContentValues().apply {
            put("firefly_status", FireflySyncStatus.ERROR.name)
            put("firefly_last_error", message.trim().take(500))
        }
        writableDatabase.update(TABLE, values, "ge360_id=?", arrayOf(ge360Id.trim()))
    }

    /**
     * Esito ignoto: la richiesta puo' essere arrivata a Firefly oppure no.
     *
     * Il movimento NON viene ritentato in automatico, perche' un secondo invio
     * rischia di creare un doppione. Va verificato su Firefly e poi ripreso a
     * mano dal menu Dati.
     */
    fun markFireflyUncertain(ge360Id: String, message: String) {
        if (ge360Id.isBlank()) return
        val values = ContentValues().apply {
            put("firefly_status", FireflySyncStatus.UNCERTAIN.name)
            put("firefly_last_error", message.trim().take(500))
        }
        writableDatabase.update(TABLE, values, "ge360_id=?", arrayOf(ge360Id.trim()))
    }

    fun forJobsite(jobsiteId: String): List<FinanceRecord> {
        if (jobsiteId.isBlank()) return emptyList()
        return queryInternal("jobsite_id=?", arrayOf(jobsiteId.trim()))
    }

    fun jobsiteSummary(jobsiteId: String): JobsiteFinanceSummary {
        val rows = forJobsite(jobsiteId)
        val income = EconomicEngine.sum(rows.filter { it.type == FinanceType.INCOME }.map { EconomicEngine.cents(it.amount) })
        val expense = EconomicEngine.sum(rows.filter { it.type == FinanceType.EXPENSE }.map { EconomicEngine.cents(it.amount) })
        val result = EconomicEngine.profit(income, listOf(expense))
        return JobsiteFinanceSummary(EconomicEngine.euroDouble(income), EconomicEngine.euroDouble(expense),
            EconomicEngine.euroDouble(result.profit), rows.size)
    }

    /**
     * Totali del mese [yearMonth], nel formato "AAAA-MM".
     *
     * Una sola query aggregata: restituisce al massimo quattro righe
     * (entrata/uscita per azienda/privato) invece dell'intero archivio.
     */
    fun monthSummary(yearMonth: String, jobsiteId: String = ""): MonthFinanceSummary {
        var summary = MonthFinanceSummary()
        readableDatabase.rawQuery(
            "SELECT type, scope, SUM(CAST(ROUND(amount*100) AS INTEGER)) FROM $TABLE WHERE date LIKE ?" +
                (if (jobsiteId.isBlank()) "" else " AND jobsite_id=? AND scope=?") + " GROUP BY type, scope",
            if (jobsiteId.isBlank()) arrayOf("$yearMonth%") else arrayOf("$yearMonth%", jobsiteId, FinanceScope.BUSINESS.name)
        ).use { c ->
            while (c.moveToNext()) {
                val income = parseType(c.getString(0)) == FinanceType.INCOME
                val business = parseScope(c.getString(1)) == FinanceScope.BUSINESS
                val total = EconomicEngine.euros(c.getLong(2)).toDouble()
                summary = when {
                    income && business -> summary.copy(
                        income = summary.income + total,
                        businessIncome = summary.businessIncome + total
                    )
                    income -> summary.copy(
                        income = summary.income + total,
                        privateIncome = summary.privateIncome + total
                    )
                    business -> summary.copy(
                        expense = summary.expense + total,
                        businessExpense = summary.businessExpense + total
                    )
                    else -> summary.copy(
                        expense = summary.expense + total,
                        privateExpense = summary.privateExpense + total
                    )
                }
            }
        }
        return summary
    }

    fun exportJson(): String {
        val root = JSONObject()
        root.put("schema", "ge360.spese.v3")
        root.put("exported_at", System.currentTimeMillis())
        val rows = JSONArray()
        all().forEach { rows.put(toJson(it)) }
        root.put("transactions", rows)
        root.put("compensationGuards", JSONArray().apply {
            compensationGuards().forEach { row -> put(JSONObject().put("financeUuid",row.financeUuid)
                .put("paymentUuid",row.paymentUuid).put("createdAt",row.createdAt)) }
        })
        root.put("auditHistory", JSONArray().apply {
            auditHistory().forEach { row -> put(JSONObject().apply {
                put("uuid", row.uuid); put("financeUuid", row.financeUuid); put("type", row.type)
                put("reason", row.reason); put("createdAt", row.createdAt)
                put("before", row.before); put("after", row.after)
            }) }
        })
        return root.toString(2)
    }

    /** Data Hub copy: private movements and history never leave the phone. */
    fun exportForSyncJson(): String = FinanceSyncExport.businessOnly(JSONObject(exportJson())).toString()

    /** Semicolons, decimal comma and byte order mark: the format an Italian spreadsheet opens correctly. */
    fun exportCsv(): String = buildString {
        append('\uFEFF')
        appendLine("id;ge360_id;tipo;importo;categoria;nota;data;ambito;jobsite_id;codice_cantiere;cantiere;firefly_id;firefly_status")
        all().forEach { r ->
            appendLine(
                listOf(
                    r.id.toString(), q(r.ge360Id), r.type.name, MoneyInput.format(EconomicEngine.cents(r.amount)), q(r.category), q(r.note),
                    r.date, r.scope.name, q(r.jobsiteId), q(r.jobsiteCode), q(r.jobsiteTitle),
                    q(r.fireflyId), r.fireflyStatus.name
                ).joinToString(";")
            )
        }
    }

    fun importJson(json: String, replaceAll: Boolean, allowArchiveReplacement: Boolean = false): Int {
        val root = JSONObject(json)
        val schema = root.optString("schema", "")
        val rows = root.getJSONArray("transactions")
        val db = writableDatabase
        var imported = 0
        db.beginTransaction()
        try {
            if (replaceAll) {
                require(allowArchiveReplacement || (auditHistory().isEmpty() && compensationGuards().isEmpty() &&
                    all().none { ExpenseControlPolicy.generatedCompensation(it.ge360Id) })) {
                    "Archivio con storico o collegamenti protetti: usa il ripristino completo GE360"
                }
                db.delete(TABLE, null, null)
                db.delete("finance_audit", null, null)
                db.delete("finance_compensation_guard", null, null)
            }
            for (i in 0 until rows.length()) {
                val source = rows.getJSONObject(i)
                val legacy = schema == "spese360.v1" || !source.has("ge360_id") || source.optString("ge360_id").isBlank()
                val incoming = if (legacy) legacyFromJson(source) else fromJson(source)
                val existing = if (legacy) findLegacyDuplicate(incoming) else getByGe360Id(incoming.ge360Id)
                if (existing != null) {
                    require(existing.copy(id=0, updatedAt=0, createdAt=0) ==
                        incoming.copy(id=0, ge360Id=existing.ge360Id, updatedAt=0, createdAt=0)) {
                        "Movimento divergente: importazione non sovrascrive lo storico"
                    }
                } else {
                    require(replaceAll || auditHistory(incoming.ge360Id).none { it.type == "DELETE" }) {
                        "Movimento cancellato nello storico: importazione non lo ricrea"
                    }
                    require(incoming.amount.isFinite()) { "Importo backup non valido" }
                    db.insertOrThrow(TABLE, null, toValues(incoming))
                }
                imported++
            }
            val guards = if (root.has("compensationGuards")) root.getJSONArray("compensationGuards") else JSONArray()
            for (i in 0 until guards.length()) {
                val row = guards.getJSONObject(i)
                val guard = CompensationGuard(row.getString("financeUuid"),row.getString("paymentUuid"),row.getLong("createdAt"))
                require(guard.paymentUuid.isNotBlank() && guard.createdAt >= 0 &&
                    getByGe360Id(guard.financeUuid)?.let { it.type == FinanceType.EXPENSE && it.scope == FinanceScope.BUSINESS } == true)
                val old = compensationGuards().singleOrNull { it.financeUuid == guard.financeUuid }
                if (old != null) require(old == guard) { "Protezione Compensi divergente" }
                else db.insertOrThrow("finance_compensation_guard",null,ContentValues().apply {
                    put("finance_uuid",guard.financeUuid); put("payment_uuid",guard.paymentUuid); put("created_at",guard.createdAt)
                })
            }
            val history = if (root.has("auditHistory")) root.getJSONArray("auditHistory") else JSONArray()
            for (i in 0 until history.length()) {
                val row = history.getJSONObject(i)
                val event = AuditEvent(row.getString("uuid"), row.getString("financeUuid"), row.getString("type"),
                    row.getString("reason"), row.getLong("createdAt"), row.getString("before"), row.getString("after"))
                require(event.uuid.isNotBlank() && event.financeUuid.isNotBlank() &&
                    event.type in setOf("CREATE","UPDATE","DELETE") && event.createdAt >= 0)
                listOf(event.before,event.after).filter { it.isNotBlank() }.forEach {
                    require(JSONObject(it).getString("ge360_id") == event.financeUuid)
                }
                val old = auditHistory(event.financeUuid).singleOrNull { it.uuid == event.uuid }
                if (old != null) require(old == event) { "Storico Spese divergente" }
                else db.insertOrThrow("finance_audit", null, ContentValues().apply {
                    put("event_uuid",event.uuid); put("finance_uuid",event.financeUuid)
                    put("event_type",event.type); put("reason",event.reason); put("created_at",event.createdAt)
                    put("before_json",event.before); put("after_json",event.after)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return imported
    }

    private fun findLegacyDuplicate(incoming: FinanceRecord): FinanceRecord? = all().firstOrNull {
        it.type == incoming.type &&
            kotlin.math.abs(it.amount - incoming.amount) < 0.001 &&
            it.category.equals(incoming.category, true) &&
            it.note.equals(incoming.note, true) &&
            it.date == incoming.date &&
            it.scope == incoming.scope
    }

    private fun queryInternal(where: String?, args: Array<String>?): List<FinanceRecord> {
        val out = mutableListOf<FinanceRecord>()
        readableDatabase.query(TABLE, null, where, args, null, null, "date DESC, id DESC").use { c ->
            while (c.moveToNext()) out += fromCursor(c)
        }
        return out
    }

    private fun toValues(r: FinanceRecord) = ContentValues().apply {
        put("ge360_id", r.ge360Id.trim())
        put("type", r.type.name)
        put("amount", r.amount)
        put("category", r.category.trim().ifEmpty { "Altro" })
        put("note", r.note.trim())
        put("date", r.date.trim())
        put("scope", r.scope.name)
        put("jobsite_id", r.jobsiteId.trim())
        put("jobsite_code", r.jobsiteCode.trim())
        put("jobsite_title", r.jobsiteTitle.trim())
        put("firefly_id", r.fireflyId.trim())
        put("firefly_status", r.fireflyStatus.name)
        put("firefly_last_error", r.fireflyLastError.trim())
        put("firefly_synced_at", r.fireflySyncedAt)
        put("created_at", r.createdAt)
        put("updated_at", r.updatedAt)
    }

    private fun fromCursor(c: Cursor) = FinanceRecord(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
        type = FinanceType.valueOf(c.getString(c.getColumnIndexOrThrow("type"))),
        amount = c.getDouble(c.getColumnIndexOrThrow("amount")),
        category = c.getString(c.getColumnIndexOrThrow("category")),
        note = c.getString(c.getColumnIndexOrThrow("note")),
        date = c.getString(c.getColumnIndexOrThrow("date")),
        scope = FinanceScope.valueOf(c.getString(c.getColumnIndexOrThrow("scope"))),
        jobsiteId = c.getString(c.getColumnIndexOrThrow("jobsite_id")),
        jobsiteCode = c.getString(c.getColumnIndexOrThrow("jobsite_code")),
        jobsiteTitle = c.getString(c.getColumnIndexOrThrow("jobsite_title")),
        fireflyId = c.getString(c.getColumnIndexOrThrow("firefly_id")),
        fireflyStatus = parseFireflyStatus(c.getString(c.getColumnIndexOrThrow("firefly_status"))),
        fireflyLastError = c.getString(c.getColumnIndexOrThrow("firefly_last_error")),
        fireflySyncedAt = c.getLong(c.getColumnIndexOrThrow("firefly_synced_at")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
    )

    private fun toJson(r: FinanceRecord) = JSONObject().apply {
        put("id", r.id)
        put("ge360_id", r.ge360Id)
        put("type", r.type.name.lowercase(Locale.ROOT))
        put("amount", r.amount)
        put("category", r.category)
        put("note", r.note)
        put("date", r.date)
        put("scope", r.scope.name.lowercase(Locale.ROOT))
        put("jobsite_id", r.jobsiteId)
        put("jobsite_code", r.jobsiteCode)
        put("jobsite_title", r.jobsiteTitle)
        put("firefly_id", r.fireflyId)
        put("firefly_status", r.fireflyStatus.name.lowercase(Locale.ROOT))
        put("firefly_last_error", r.fireflyLastError)
        put("firefly_synced_at", r.fireflySyncedAt)
        put("created_at", r.createdAt)
        put("updated_at", r.updatedAt)
    }

    private fun fromJson(o: JSONObject) = FinanceRecord(
        ge360Id = o.optString("ge360_id", UUID.randomUUID().toString()),
        type = parseType(o.optString("type", "expense")),
        amount = o.optDouble("amount", 0.0),
        category = o.optString("category", "Altro"),
        note = o.optString("note", ""),
        date = o.optString("date", ""),
        scope = parseScope(o.optString("scope", "business")),
        jobsiteId = o.optString("jobsite_id", ""),
        jobsiteCode = o.optString("jobsite_code", ""),
        jobsiteTitle = o.optString("jobsite_title", ""),
        fireflyId = o.optString("firefly_id", ""),
        fireflyStatus = parseFireflyStatus(o.optString("firefly_status", "pending")),
        fireflyLastError = o.optString("firefly_last_error", ""),
        fireflySyncedAt = o.optLong("firefly_synced_at", 0),
        createdAt = o.optLong("created_at", System.currentTimeMillis()),
        updatedAt = o.optLong("updated_at", System.currentTimeMillis())
    )

    private fun legacyFromJson(o: JSONObject) = FinanceRecord(
        ge360Id = UUID.randomUUID().toString(),
        type = parseType(o.optString("type", "expense")),
        amount = o.optDouble("amount", 0.0),
        category = o.optString("category", "Altro"),
        note = o.optString("note", ""),
        date = o.optString("date", ""),
        scope = parseScope(o.optString("scope", "business"))
    )

    private fun parseType(value: String) = if (value.equals("income", true)) FinanceType.INCOME else FinanceType.EXPENSE
    private fun parseScope(value: String) = if (value.equals("private", true)) FinanceScope.PRIVATE else FinanceScope.BUSINESS
    private fun parseFireflyStatus(value: String) = runCatching {
        FireflySyncStatus.valueOf(value.trim().uppercase(Locale.ROOT))
    }.getOrDefault(FireflySyncStatus.PENDING)
    /** Text starting like a formula would be executed by a spreadsheet: keep it text. */
    private fun q(value: String): String {
        val safe = if (value.firstOrNull() in setOf('=', '+', '-', '@')) "'$value" else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    companion object {
        const val FILTER_ALL = "Tutti"
        val FILTERS = listOf(
            "Tutti",
            "Azienda",
            "Privato",
            "Entrate",
            "Uscite",
            "Uscite azienda",
            "Uscite private",
            "Entrate azienda",
            "Entrate private",
            "Con cantiere"
        )

        val BUSINESS_EXPENSE_CATEGORIES = listOf(
            "Materiali", "Carburante", "Attrezzi", "Collaboratori", "Collaboratori esterni", "Subappalti",
            "Smaltimenti", "Trasporti", "Noleggi", "Assicurazioni", "Commercialista",
            "Telefono / Internet", "Altro"
        )
        val PRIVATE_EXPENSE_CATEGORIES = listOf(
            "Casa", "Spesa", "Auto", "Bollette", "Salute", "Famiglia", "Svago", "Viaggi", "Altro"
        )
        val BUSINESS_INCOME_CATEGORIES = listOf(
            "Cliente", "Acconto cliente", "Saldo cliente", "Rimborso", "Vendita", "Altro"
        )
        val PRIVATE_INCOME_CATEGORIES = listOf(
            "Stipendio", "Rimborso", "Vendita", "Regalo", "Altro"
        )

        // Compatibilità per eventuali chiamanti esterni al modulo.
        val EXPENSE_CATEGORIES = (BUSINESS_EXPENSE_CATEGORIES + PRIVATE_EXPENSE_CATEGORIES).distinct()
        val INCOME_CATEGORIES = (BUSINESS_INCOME_CATEGORIES + PRIVATE_INCOME_CATEGORIES).distinct()

        private const val TABLE = "finance_transactions"
        private const val DB_NAME = "ge360_spese.db"
        private const val DB_VERSION = 3
    }
}