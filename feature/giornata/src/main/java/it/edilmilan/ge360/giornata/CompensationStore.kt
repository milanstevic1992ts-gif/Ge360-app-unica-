package it.edilmilan.ge360.giornata

import android.content.ContentValues
import android.content.Context
import it.edilmilan.ge360.spese.FinanceStore
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import it.edilmilan.ge360.core.common.db.atomicWrite
import it.edilmilan.ge360.core.common.economy.ExpenseControlPolicy
import it.edilmilan.ge360.core.common.economy.EconomicEngine

/**
 * Offline-only ledger for confirmed accruals and manually registered payments.
 * Independent of the legacy FinanceStore / SlobodanWeeklyPay ledger.
 *
 * No payment creates a FinanceRecord; optional finance UUID is only a cross-reference.
 * Backup is versioned; import is transactional and never overwrites an existing UUID in merge mode.
 */
data class CompensationInvoiceLinkV1(
    val ge360Id: String,
    val accrualGe360Id: String,
    val scannerDocumentGe360Id: String
) {
    init {
        require(ge360Id.isNotBlank() && accrualGe360Id.isNotBlank() &&
            scannerDocumentGe360Id.isNotBlank())
    }
}

class CompensationStore(context: Context) :
    PreservingSQLiteOpenHelper(context, DATABASE, VERSION) {
    private val appContext = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE agreements(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            collaborator_id TEXT NOT NULL,
            mode TEXT NOT NULL,
            amount_cents INTEGER NOT NULL CHECK(amount_cents >= 0),
            currency TEXT NOT NULL DEFAULT 'EUR',
            description TEXT NOT NULL DEFAULT '',
            jobsite_id TEXT NOT NULL DEFAULT ''
        )""")
        db.execSQL("""CREATE TABLE accruals(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            agreement_id TEXT NOT NULL,
            amount_cents INTEGER NOT NULL CHECK(amount_cents >= 0),
            status TEXT NOT NULL,
            period_start TEXT NOT NULL,
            period_end TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT ''
        )""")
        db.execSQL("CREATE INDEX idx_comp_accrual_agreement ON accruals(agreement_id)")
        db.execSQL("""CREATE TABLE payments(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            accrual_id TEXT NOT NULL,
            kind TEXT NOT NULL,
            amount_cents INTEGER NOT NULL CHECK(amount_cents > 0),
            recorded_at TEXT NOT NULL,
            proof_document_id TEXT NOT NULL DEFAULT '',
            finance_record_id TEXT NOT NULL DEFAULT '',
            reverses_payment_id TEXT NOT NULL DEFAULT ''
        )""")
        db.execSQL("CREATE INDEX idx_comp_payment_accrual ON payments(accrual_id)")
        db.execSQL("CREATE UNIQUE INDEX idx_comp_proof_ref ON payments(proof_document_id) WHERE proof_document_id <> '' AND kind='PAYMENT'")
        db.execSQL("CREATE UNIQUE INDEX idx_comp_finance_ref ON payments(finance_record_id) WHERE finance_record_id <> '' AND kind = 'PAYMENT'")
        db.execSQL("""CREATE TABLE invoice_links(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            accrual_id TEXT NOT NULL,
            scanner_document_id TEXT NOT NULL UNIQUE
        )""")
        db.execSQL("CREATE INDEX idx_comp_invoice_accrual ON invoice_links(accrual_id)")
        createAllocations(db)
    }

    override fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion == 1 && newVersion == 2)
        createAllocations(db)
    }

    private fun createAllocations(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS allocations(
            ge360_id TEXT PRIMARY KEY NOT NULL, accrual_id TEXT NOT NULL,
            jobsite_id TEXT NOT NULL, amount_cents INTEGER NOT NULL CHECK(amount_cents > 0),
            created_at INTEGER NOT NULL, reason TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_comp_allocation_accrual ON allocations(accrual_id)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS allocation_reversals(
            allocation_id TEXT PRIMARY KEY NOT NULL, created_at INTEGER NOT NULL, reason TEXT NOT NULL)""")
    }

    data class Allocation(val uuid: String, val accrualId: String, val jobsiteId: String,
                          val cents: Long, val createdAt: Long, val reason: String)

    data class AllocationReversal(val allocationId: String, val createdAt: Long, val reason: String)
    fun allocationReversals(): List<AllocationReversal> = read("allocation_reversals","created_at, allocation_id") {
        AllocationReversal(it.str("allocation_id"),it.long("created_at"),it.str("reason"))
    }
    fun allocations(): List<Allocation> {
        val reversed = allocationReversals().map { it.allocationId }.toSet()
        return allocationHistory().filterNot { it.uuid in reversed }
    }
    fun reverseAllocation(uuid: String, reason: String) = writableDatabase.atomicWrite {
        require(ExpenseControlPolicy.validOverride(reason))
        val original = allocations().singleOrNull { it.uuid == uuid } ?: error("Ripartizione assente o già stornata")
        writableDatabase.insertOrThrow("allocation_reversals",null,ContentValues().apply {
            put("allocation_id",uuid); put("created_at",maxOf(System.currentTimeMillis(),original.createdAt)); put("reason",reason.trim())
        })
    }

    fun allocationHistory(): List<Allocation> = read("allocations", "created_at, ge360_id") { c ->
        Allocation(c.str("ge360_id"), c.str("accrual_id"), c.str("jobsite_id"),
            c.long("amount_cents"), c.long("created_at"), c.str("reason"))
    }

    private fun insertAllocation(db: SQLiteDatabase, row: Allocation) {
        db.insertOrThrow("allocations", null, ContentValues().apply {
            put("ge360_id",row.uuid); put("accrual_id",row.accrualId); put("jobsite_id",row.jobsiteId)
            put("amount_cents",row.cents); put("created_at",row.createdAt); put("reason",row.reason)
        })
    }

    private fun validateAllocation(row: Allocation, accrual: CompensationAccrualV1,
                                   agreement: CompensationAgreementV1) {
        require(row.uuid.isNotBlank() && row.jobsiteId.isNotBlank() && row.createdAt >= 0 &&
            ExpenseControlPolicy.validOverride(row.reason) && accrual.status == CompensationAccrualStatus.CONFIRMED)
        require(agreement.jobsiteGe360Id.isNullOrBlank() || agreement.jobsiteGe360Id == row.jobsiteId) {
            "Accordo già attribuito a un altro cantiere"
        }
    }

    /** Append-only distribution of existing cost, never creates another accrual. */
    fun allocate(row: Allocation) = writableDatabase.atomicWrite {
        val accrual = accruals().single { it.ge360Id == row.accrualId }
        val agreement = agreements().single { it.ge360Id == accrual.agreementGe360Id }
        validateAllocation(row, accrual, agreement)
        val current = allocations().filter { it.accrualId == row.accrualId }
        require(allocationHistory().none { it.uuid == row.uuid })
        ExpenseControlPolicy.remainingAllocation(accrual.amountCents, current.map { it.cents } + row.cents)
        insertAllocation(writableDatabase, row)
    }

    fun agreements(): List<CompensationAgreementV1> =
        read("agreements", "collaborator_id, ge360_id") { c ->
            CompensationAgreementV1(
                ge360Id = c.str("ge360_id"),
                collaboratorGe360Id = c.str("collaborator_id"),
                mode = CompensationMode.valueOf(c.str("mode")),
                agreedAmountCents = c.long("amount_cents"),
                description = c.str("description"),
                currency = c.str("currency"),
                jobsiteGe360Id = c.str("jobsite_id").ifBlank { null }
            )
        }

    fun accruals(): List<CompensationAccrualV1> =
        read("accruals", "period_start DESC, ge360_id") { c ->
            CompensationAccrualV1(
                ge360Id = c.str("ge360_id"),
                agreementGe360Id = c.str("agreement_id"),
                amountCents = c.long("amount_cents"),
                status = CompensationAccrualStatus.valueOf(c.str("status")),
                periodStart = LocalDate.parse(c.str("period_start")),
                periodEnd = LocalDate.parse(c.str("period_end")),
                description = c.str("description")
            )
        }

    fun payments(): List<CompensationPaymentEventV1> =
        read("payments", "recorded_at, ge360_id") { c ->
            CompensationPaymentEventV1(
                ge360Id = c.str("ge360_id"),
                accrualGe360Id = c.str("accrual_id"),
                kind = CompensationPaymentKind.valueOf(c.str("kind")),
                amountCents = c.long("amount_cents"),
                recordedAt = LocalDate.parse(c.str("recorded_at")),
                proofDocumentGe360Id = c.str("proof_document_id").ifBlank { null },
                financeRecordGe360Id = c.str("finance_record_id").ifBlank { null },
                reversesPaymentGe360Id = c.str("reverses_payment_id").ifBlank { null }
            )
        }

    /** Both rows are written in one SQLite transaction, never as a half-created compensation. */
    fun saveConfirmedAccrual(agreement: CompensationAgreementV1, accrual: CompensationAccrualV1,
                             initialAllocations: List<Allocation> = emptyList()) {
        require(accrual.agreementGe360Id == agreement.ge360Id) {
            "Accordo e maturato non corrispondenti"
        }
        require(accrual.status == CompensationAccrualStatus.CONFIRMED) {
            "Questa operazione richiede un maturato confermato"
        }
        CompensationLedgerRulesV1.validatePeriod(agreement.mode, accrual)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existingAgreements = agreements()
            val existingAccruals = accruals()
            require(existingAgreements.none { it.ge360Id == agreement.ge360Id }) { "Accordo già registrato" }
            require(existingAccruals.none { it.ge360Id == accrual.ge360Id }) { "Maturato già registrato" }
            require(!PersonnelPayRules.isDefault(agreement)) { "Un profilo paga non è un costo maturato" }
            if (agreement.mode == CompensationMode.WEEKLY) {
                require(!PersonnelPayRules.weeklyExists(agreement.collaboratorGe360Id, accrual.periodStart,
                    existingAgreements, existingAccruals)) { "Compenso settimanale già registrato per questa persona" }
                FinanceStore(appContext).use { finance ->
                    require(finance.getByGe360Id("weekly-pay:${agreement.collaboratorGe360Id}:${accrual.periodStart}") == null) {
                        "Pagamento settimanale storico già presente in Spese: non duplicarlo"
                    }
                }
            }
            require(initialAllocations.distinctBy { it.uuid }.size == initialAllocations.size)
            val knownIds = allocationHistory().map { it.uuid }.toSet()
            initialAllocations.forEach {
                require(it.accrualId == accrual.ge360Id && it.uuid !in knownIds)
                validateAllocation(it, accrual, agreement)
            }
            ExpenseControlPolicy.remainingAllocation(accrual.amountCents, initialAllocations.map { it.cents })
            db.insertOrThrow("agreements", null, agreementValues(agreement))
            db.insertOrThrow("accruals", null, accrualValues(accrual))
            initialAllocations.forEach { insertAllocation(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    internal fun savePayDefault(expected: PersonnelPayDefault?, next: PersonnelPayDefault) =
        writableDatabase.atomicWrite {
            require(PersonnelPayRules.current(agreements(), next.personId) == expected) { "Paga cambiata: riapri la scheda" }
            require(next.revision > (expected?.revision ?: 0L))
            writableDatabase.insertOrThrow("agreements", null, agreementValues(next.agreement()))
        }

    fun saveAgreement(agreement: CompensationAgreementV1) {
        writableDatabase.beginTransaction()
        try {
            require(agreements().none { it.ge360Id == agreement.ge360Id }) {
                "Accordo già presente: nessuna sovrascrittura silenziosa"
            }
            writableDatabase.insertOrThrow("agreements", null, agreementValues(agreement))
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    fun saveAccrual(accrual: CompensationAccrualV1) {
        writableDatabase.beginTransaction()
        try {
            val agreement = agreements().singleOrNull { it.ge360Id == accrual.agreementGe360Id }
                ?: error("Accordo non trovato")
            require(!PersonnelPayRules.isDefault(agreement)) { "Un profilo paga non è un maturato" }
            require(accruals().none { it.ge360Id == accrual.ge360Id }) { "Maturato già registrato" }
            CompensationLedgerRulesV1.validatePeriod(agreement.mode, accrual)
            if (agreement.mode == CompensationMode.WEEKLY) require(!PersonnelPayRules.weeklyExists(
                agreement.collaboratorGe360Id, accrual.periodStart, agreements(), accruals())) {
                "Compenso settimanale già registrato"
            }
            writableDatabase.insertOrThrow("accruals", null, accrualValues(accrual))
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    fun recordPayment(event: CompensationPaymentEventV1) {
        writableDatabase.beginTransaction()
        try {
            val accrual = accruals().singleOrNull { it.ge360Id == event.accrualGe360Id }
                ?: error("Maturato non trovato")
            val recorded = payments()
            require(recorded.none { it.ge360Id == event.ge360Id }) { "Evento già registrato" }
            require(event.financeRecordGe360Id.isNullOrBlank()) {
                "Registra prima il pagamento, poi collega il movimento Spese verificato"
            }
            if (event.kind == CompensationPaymentKind.REVERSAL) {
                val original = recorded.single { it.ge360Id == event.reversesPaymentGe360Id }
                val reserved = it.edilmilan.ge360.spese.FinanceStore(appContext).use { finance ->
                    finance.compensationGuards().any { it.paymentUuid == original.ge360Id } ||
                        finance.getByGe360Id("ge360-compensi-payment:${original.ge360Id}") != null
                }
                require(original.financeRecordGe360Id.isNullOrBlank() && !reserved) {
                    "Pagamento collegato o riservato a Spese: riconciliazione contabile necessaria"
                }
            } else {
                val reversed = recorded.mapNotNull { it.reversesPaymentGe360Id }.toSet()
                require(recorded.none { it.kind == CompensationPaymentKind.PAYMENT &&
                    it.ge360Id !in reversed && it.accrualGe360Id == event.accrualGe360Id &&
                    it.amountCents == event.amountCents && it.recordedAt == event.recordedAt }) {
                    "Pagamento simile già registrato: controlla lo storico prima di procedere"
                }
            }
            // A linked FinanceRecord must be unique across all accruals, not just this one.
            val financeId = event.financeRecordGe360Id?.takeIf(String::isNotBlank)
            require(financeId == null || recorded.none {
                it.kind == CompensationPaymentKind.PAYMENT && it.financeRecordGe360Id == financeId
            }) { "Movimento Spese già collegato a un altro pagamento" }
            CompensationLedgerRulesV1.balance(
                accrual, recorded.filter { it.accrualGe360Id == accrual.ge360Id } + event
            )
            writableDatabase.insertOrThrow("payments", null, paymentValues(event))
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    /** Full reversal of a payment whose expense was generated by the app; the caller then removes
     * that expense. The original event stays in the ledger. Repeating the call is harmless. */
    internal fun reverseGeneratedPayment(paymentId: String): Unit = writableDatabase.atomicWrite {
        val events = payments()
        val original = events.singleOrNull { it.ge360Id == paymentId && it.kind == CompensationPaymentKind.PAYMENT }
            ?: error("Pagamento non trovato in Compensi")
        if (events.any { it.reversesPaymentGe360Id == paymentId }) return@atomicWrite
        val generated = ExpenseControlPolicy.COMPENSATION_PREFIX + paymentId
        require(original.financeRecordGe360Id.isNullOrBlank() || original.financeRecordGe360Id == generated) {
            "Pagamento collegato a un'uscita inserita a mano: correggilo da Paghe e cottimi"
        }
        FinanceStore(appContext).use { finance ->
            val expense = finance.getByGe360Id(generated)
            require(expense?.fireflyStatus != it.edilmilan.ge360.spese.FireflySyncStatus.UNCERTAIN) {
                "Esito Firefly incerto: riconcilia prima di annullare"
            }
        }
        val reversal = CompensationPaymentEventV1(java.util.UUID.randomUUID().toString(), original.accrualGe360Id,
            CompensationPaymentKind.REVERSAL, original.amountCents, maxOf(LocalDate.now(), original.recordedAt),
            reversesPaymentGe360Id = paymentId)
        val accrual = accruals().single { it.ge360Id == original.accrualGe360Id }
        CompensationLedgerRulesV1.balance(accrual, events.filter { it.accrualGe360Id == accrual.ge360Id } + reversal)
        writableDatabase.insertOrThrow("payments", null, paymentValues(reversal))
    }

    /** A work entered by mistake is marked as voided, never deleted. */
    internal fun voidAccrual(accrualId: String): Unit = writableDatabase.atomicWrite {
        val accrual = accruals().singleOrNull { it.ge360Id == accrualId } ?: error("Lavoro non trovato")
        if (accrual.status == CompensationAccrualStatus.VOIDED) return@atomicWrite
        require(activePayments(accrualId, payments()).isEmpty()) { "Annulla prima i pagamenti di questo lavoro" }
        require(allocationHistory().none { it.accrualId == accrualId }) { "Lavoro ripartito sui cantieri: correggilo da Paghe e cottimi" }
        require(invoices().none { it.accrualGe360Id == accrualId }) { "Lavoro con fattura allegata: non annullabile" }
        markVoided(accrualId)
    }

    private fun markVoided(accrualId: String) {
        require(writableDatabase.update("accruals", ContentValues().apply { put("status", CompensationAccrualStatus.VOIDED.name) },
            "ge360_id=?", arrayOf(accrualId)) == 1) { "Lavoro non annullato" }
    }

    private fun activePayments(accrualId: String, events: List<CompensationPaymentEventV1>): List<CompensationPaymentEventV1> {
        val reversed = events.mapNotNull { it.reversesPaymentGe360Id }.toSet()
        return events.filter { it.accrualGe360Id == accrualId && it.kind == CompensationPaymentKind.PAYMENT && it.ge360Id !in reversed }
    }

    /**
     * Links to an existing FinanceStore expense. It does NOT create a second expense.
     * The caller must supply the current FinanceRecord; no matching by amount alone.
     */
    fun linkFinanceRecord(paymentId: String, finance: it.edilmilan.ge360.spese.FinanceRecord) {
        require(paymentId.isNotBlank()) { "Identificativo pagamento mancante" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val events = payments()
            val payment = events.singleOrNull { it.ge360Id == paymentId }
                ?: error("Pagamento del nuovo registro non trovato")
            require(payment.kind == CompensationPaymentKind.PAYMENT) {
                "Impossibile associare un evento di storno"
            }
            require(events.none { it.kind == CompensationPaymentKind.REVERSAL &&
                it.reversesPaymentGe360Id == paymentId }) {
                "Un pagamento già stornato non può essere associato a Spese"
            }
            val accrual = accruals().singleOrNull { it.ge360Id == payment.accrualGe360Id }
                ?: error("Maturato del pagamento assente")
            val agreement = agreements().singleOrNull { it.ge360Id == accrual.agreementGe360Id }
                ?: error("Accordo del maturato assente")
            CompensationFinanceReconciliation.validateLink(
                payment, finance, agreement.jobsiteGe360Id
            )
            require(events.none { it.ge360Id != paymentId &&
                it.kind == CompensationPaymentKind.PAYMENT &&
                it.financeRecordGe360Id == finance.ge360Id }) {
                "La stessa uscita è già associata a un altro pagamento"
            }
            // Protect the live finance record before committing this DB link.
            // Independent DBs: a failed second commit leaves a conservative guard.
            it.edilmilan.ge360.spese.FinanceStore(appContext).use {
                it.protectCompensationLink(finance,paymentId)
            }
            if (payment.financeRecordGe360Id == finance.ge360Id) {
                db.setTransactionSuccessful()
                return
            }
            require(payment.financeRecordGe360Id.isNullOrBlank()) {
                "Pagamento già associato a un altro documento Spese"
            }
            val changed = db.update("payments",
                ContentValues().apply { put("finance_record_id", finance.ge360Id) },
                "ge360_id=? AND kind='PAYMENT' AND finance_record_id=''",
                arrayOf(paymentId))
            require(changed == 1) { "Collegamento non salvato: riprovare" }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Reference an existing Scanner PDF; no proof automatically marks a bank transfer as verified. */
    fun attachPaymentProof(paymentId: String, scannerDocumentGe360Id: String) {
        require(paymentId.isNotBlank() && scannerDocumentGe360Id.isNotBlank())
        val db = writableDatabase
        db.beginTransaction()
        try {
            val all = payments()
            val payment = all.singleOrNull { it.ge360Id == paymentId }
                ?: error("Evento pagamento non trovato")
            require(payment.kind == CompensationPaymentKind.PAYMENT) {
                "Non si può aggiungere una prova a uno storno"
            }
            require(all.none { it.ge360Id != paymentId &&
                it.proofDocumentGe360Id == scannerDocumentGe360Id }) {
                "Documento già utilizzato come prova per un altro pagamento"
            }
            if (payment.proofDocumentGe360Id == scannerDocumentGe360Id) {
                db.setTransactionSuccessful()
                return
            }
            require(payment.proofDocumentGe360Id.isNullOrBlank()) {
                "Esiste già una prova associata a questo pagamento"
            }
            require(db.update("payments",
                ContentValues().apply { put("proof_document_id", scannerDocumentGe360Id) },
                "ge360_id=? AND kind='PAYMENT' AND proof_document_id=''",
                arrayOf(paymentId)) == 1) {
                "Prova pagamento non collegata"
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun invoices(): List<CompensationInvoiceLinkV1> =
        read("invoice_links", "accrual_id, ge360_id") { c ->
            CompensationInvoiceLinkV1(c.str("ge360_id"), c.str("accrual_id"),
                c.str("scanner_document_id"))
        }

    fun attachInvoice(link: CompensationInvoiceLinkV1) {
        writableDatabase.beginTransaction()
        try {
            require(accruals().any { it.ge360Id == link.accrualGe360Id }) {
                "Maturato della fattura mancante"
            }
            require(invoices().none {
                it.ge360Id == link.ge360Id ||
                    it.scannerDocumentGe360Id == link.scannerDocumentGe360Id
            }) { "Fattura già associata" }
            writableDatabase.insertOrThrow("invoice_links", null, invoiceValues(link))
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    fun balance(accrual: CompensationAccrualV1): CompensationBalanceV1 =
        CompensationLedgerRulesV1.balance(accrual,
            payments().filter { it.accrualGe360Id == accrual.ge360Id })

    /** No blob or PDF: document references stay with the authoritative DocumentStore. */
    fun exportJson(): String = JSONObject()
        .put("schema", SCHEMA)
        .put("exportedAt", System.currentTimeMillis())
        .put("agreements", JSONArray().apply { agreements().forEach { put(agreementJson(it)) } })
        .put("accruals", JSONArray().apply { accruals().forEach { put(accrualJson(it)) } })
        .put("payments", JSONArray().apply { payments().forEach { put(paymentJson(it)) } })
        .put("invoiceLinks", JSONArray().apply { invoices().forEach { put(invoiceJson(it)) } })
        .put("allocationReversals", JSONArray().apply { allocationReversals().forEach { row ->
            put(JSONObject().put("allocationId",row.allocationId).put("createdAt",row.createdAt).put("reason",row.reason))
        } })
        .put("allocations", JSONArray().apply { allocationHistory().forEach { row ->
            put(JSONObject().put("uuid",row.uuid).put("accrualId",row.accrualId).put("jobsiteId",row.jobsiteId)
                .put("cents",row.cents).put("createdAt",row.createdAt).put("reason",row.reason))
        } })
        .toString(2)

    fun importJson(json: String, replaceAll: Boolean): Int {
        val root = JSONObject(json)
        require(root.optString("schema") == SCHEMA) { "Formato backup Compensi sconosciuto" }
        val ag = decodeArray(root, "agreements", ::agreementFromJson)
        val ac = decodeArray(root, "accruals", ::accrualFromJson)
        val pay = decodeArray(root, "payments", ::paymentFromJson)
        val allocations = if (root.has("allocations")) decodeArray(root,"allocations") { row ->
            Allocation(row.getString("uuid"), row.getString("accrualId"), row.getString("jobsiteId"),
                row.getLong("cents"), row.getLong("createdAt"), row.getString("reason"))
        } else emptyList()
        require(allocations.distinctBy { it.uuid }.size == allocations.size)
        val reversals = if (root.has("allocationReversals")) decodeArray(root,"allocationReversals") { row ->
            AllocationReversal(row.getString("allocationId"),row.getLong("createdAt"),row.getString("reason"))
        } else emptyList()
        require(reversals.distinctBy { it.allocationId }.size == reversals.size)
        val invoices = if (root.has("invoiceLinks")) {
            decodeArray(root, "invoiceLinks", ::invoiceFromJson)
        } else emptyList()
        require(invoices.distinctBy { it.ge360Id }.size == invoices.size)
        require(invoices.distinctBy { it.scannerDocumentGe360Id }.size == invoices.size)
        require(ag.distinctBy { it.ge360Id }.size == ag.size)
        require(ac.distinctBy { it.ge360Id }.size == ac.size)
        require(pay.distinctBy { it.ge360Id }.size == pay.size)

        val db = writableDatabase
        db.beginTransaction()
        try {
            if (replaceAll) {
                db.delete("allocation_reversals", null, null)
                db.delete("allocations", null, null)
                db.delete("invoice_links", null, null)
                db.delete("payments", null, null)
                db.delete("accruals", null, null)
                db.delete("agreements", null, null)
            }
            var inserted = 0
            ag.forEach { candidate ->
                val existing = agreements().singleOrNull { it.ge360Id == candidate.ge360Id }
                if (existing != null) {
                    require(existing == candidate) {
                        "Accordo già presente con dati divergenti; merge annullato"
                    }
                } else {
                    db.insertOrThrow("agreements", null, agreementValues(candidate))
                    inserted++
                }
            }
            val allAgreements = agreements().associateBy { it.ge360Id }
            ac.forEach { candidate ->
                val parent = allAgreements[candidate.agreementGe360Id]
                    ?: error("Accordo del maturato mancante")
                require(!PersonnelPayRules.isDefault(parent)) { "Un profilo paga non può avere maturati" }
                CompensationLedgerRulesV1.validatePeriod(parent.mode, candidate)
                val existing = accruals().singleOrNull { it.ge360Id == candidate.ge360Id }
                if (existing != null) {
                    // Voiding is the only change an accrual can have, and it is final on both sides.
                    require(existing.copy(status = candidate.status) == candidate && (existing.status == candidate.status ||
                        CompensationAccrualStatus.VOIDED in listOf(existing.status, candidate.status))) {
                        "Maturato già presente con dati divergenti; merge annullato"
                    }
                    if (candidate.status == CompensationAccrualStatus.VOIDED && existing.status != candidate.status)
                        markVoided(candidate.ge360Id)
                } else {
                    db.insertOrThrow("accruals", null, accrualValues(candidate))
                    inserted++
                }
            }
            val allAccruals = accruals().associateBy { it.ge360Id }
            pay.forEach { candidate ->
                require(allAccruals.containsKey(candidate.accrualGe360Id)) {
                    "Maturato del pagamento mancante"
                }
                val current = payments()
                val existing = current.singleOrNull { it.ge360Id == candidate.ge360Id }
                if (existing != null) {
                    require(existing == candidate) {
                        "Conflitto tra eventi Compensi con lo stesso UUID: nessuna sovrascrittura"
                    }
                } else {
                    val financeId = candidate.financeRecordGe360Id?.takeIf { it.isNotBlank() }
                    require(financeId == null || current.none {
                        it.kind == CompensationPaymentKind.PAYMENT &&
                            it.financeRecordGe360Id == financeId
                    }) { "Movimento Spese già collegato a un altro evento" }
                    db.insertOrThrow("payments", null, paymentValues(candidate))
                    inserted++
                }
            }
            invoices.forEach { candidate ->
                require(allAccruals.containsKey(candidate.accrualGe360Id)) {
                    "Maturato di fattura mancante"
                }
                val current = this.invoices()
                val existing = current.singleOrNull { it.ge360Id == candidate.ge360Id }
                if (existing != null) {
                    require(existing == candidate) {
                        "Collegamento fattura già presente con dati divergenti"
                    }
                } else {
                    require(current.none {
                        it.scannerDocumentGe360Id == candidate.scannerDocumentGe360Id
                    }) { "Lo stesso documento Scanner è già collegato a un altro maturato" }
                    db.insertOrThrow("invoice_links", null, invoiceValues(candidate))
                    inserted++
                }
            }
            allocations.forEach { row ->
                val accrual = allAccruals[row.accrualId] ?: error("Maturato ripartizione mancante")
                validateAllocation(row, accrual, allAgreements.getValue(accrual.agreementGe360Id))
                val old = this.allocationHistory().singleOrNull { it.uuid == row.uuid }
                if (old != null) require(old == row) { "Ripartizione divergente" }
                else { insertAllocation(db,row); inserted++ }
            }
            reversals.forEach { row ->
                val original = allocationHistory().single { it.uuid == row.allocationId }
                require(row.createdAt >= original.createdAt && ExpenseControlPolicy.validOverride(row.reason))
                val old = allocationReversals().singleOrNull { it.allocationId == row.allocationId }
                if (old != null) require(old == row) { "Storno ripartizione divergente" }
                else db.insertOrThrow("allocation_reversals",null,ContentValues().apply {
                    put("allocation_id",row.allocationId); put("created_at",row.createdAt); put("reason",row.reason)
                })
            }
            this.allocations().groupBy { it.accrualId }.forEach { (id, rows) ->
                ExpenseControlPolicy.remainingAllocation(allAccruals.getValue(id).amountCents, rows.map { it.cents })
            }
            // Validate the complete imported ledger before committing.
            val allPayments = payments()
            val proofIds = allPayments.mapNotNull { it.proofDocumentGe360Id?.takeIf(String::isNotBlank) }
            require(proofIds.size == proofIds.distinct().size) {
                "Documento di prova collegato a più pagamenti"
            }
            require(allPayments.mapNotNull {
                if (it.kind == CompensationPaymentKind.PAYMENT) it.financeRecordGe360Id else null
            }.filter(String::isNotBlank).let { it.distinct().size == it.size }) {
                "FinanceRecord duplicato"
            }
            allAccruals.values.forEach { item ->
                val events = allPayments.filter { it.accrualGe360Id == item.ge360Id }
                if (item.status == CompensationAccrualStatus.CONFIRMED) {
                    CompensationLedgerRulesV1.balance(item, events)
                } else require(activePayments(item.ge360Id, events).isEmpty()) { "Pagamento su maturato non confermato" }
            }
            db.setTransactionSuccessful()
            return inserted
        } finally {
            db.endTransaction()
        }
    }

    private fun <T> read(table: String, order: String, convert: (Cursor) -> T): List<T> {
        val results = mutableListOf<T>()
        readableDatabase.query(table, null, null, null, null, null, order).use { c ->
            while (c.moveToNext()) results += convert(c)
        }
        return results
    }

    private fun Cursor.str(column: String) = getString(getColumnIndexOrThrow(column))
    private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))

    private fun invoiceValues(x: CompensationInvoiceLinkV1) = ContentValues().apply {
        put("ge360_id", x.ge360Id)
        put("accrual_id", x.accrualGe360Id)
        put("scanner_document_id", x.scannerDocumentGe360Id)
    }

    private fun agreementValues(x: CompensationAgreementV1) = ContentValues().apply {
        put("ge360_id", x.ge360Id)
        put("collaborator_id", x.collaboratorGe360Id)
        put("mode", x.mode.name)
        put("amount_cents", x.agreedAmountCents)
        put("currency", x.currency)
        put("description", x.description)
        put("jobsite_id", x.jobsiteGe360Id.orEmpty())
    }
    private fun accrualValues(x: CompensationAccrualV1) = ContentValues().apply {
        put("ge360_id", x.ge360Id)
        put("agreement_id", x.agreementGe360Id)
        put("amount_cents", x.amountCents)
        put("status", x.status.name)
        put("period_start", x.periodStart.toString())
        put("period_end", x.periodEnd.toString())
        put("description", x.description)
    }
    private fun paymentValues(x: CompensationPaymentEventV1) = ContentValues().apply {
        put("ge360_id", x.ge360Id)
        put("accrual_id", x.accrualGe360Id)
        put("kind", x.kind.name)
        put("amount_cents", x.amountCents)
        put("recorded_at", x.recordedAt.toString())
        put("proof_document_id", x.proofDocumentGe360Id.orEmpty())
        put("finance_record_id", x.financeRecordGe360Id.orEmpty())
        put("reverses_payment_id", x.reversesPaymentGe360Id.orEmpty())
    }

    private fun invoiceJson(x: CompensationInvoiceLinkV1) = JSONObject()
        .put("ge360Id", x.ge360Id)
        .put("accrualGe360Id", x.accrualGe360Id)
        .put("scannerDocumentGe360Id", x.scannerDocumentGe360Id)

    private fun agreementJson(x: CompensationAgreementV1) = JSONObject()
        .put("ge360Id", x.ge360Id).put("collaboratorGe360Id", x.collaboratorGe360Id)
        .put("mode", x.mode.name).put("agreedAmountCents", x.agreedAmountCents)
        .put("currency", x.currency).put("description", x.description)
        .put("jobsiteGe360Id", x.jobsiteGe360Id.orEmpty())

    private fun accrualJson(x: CompensationAccrualV1) = JSONObject()
        .put("ge360Id", x.ge360Id).put("agreementGe360Id", x.agreementGe360Id)
        .put("amountCents", x.amountCents).put("status", x.status.name)
        .put("periodStart", x.periodStart.toString()).put("periodEnd", x.periodEnd.toString())
        .put("description", x.description)

    private fun paymentJson(x: CompensationPaymentEventV1) = JSONObject()
        .put("ge360Id", x.ge360Id).put("accrualGe360Id", x.accrualGe360Id)
        .put("kind", x.kind.name).put("amountCents", x.amountCents)
        .put("recordedAt", x.recordedAt.toString())
        .put("proofDocumentGe360Id", x.proofDocumentGe360Id.orEmpty())
        .put("financeRecordGe360Id", x.financeRecordGe360Id.orEmpty())
        .put("reversesPaymentGe360Id", x.reversesPaymentGe360Id.orEmpty())

    private fun invoiceFromJson(x: JSONObject) = CompensationInvoiceLinkV1(
        ge360Id = x.getString("ge360Id"),
        accrualGe360Id = x.getString("accrualGe360Id"),
        scannerDocumentGe360Id = x.getString("scannerDocumentGe360Id")
    )

    private fun agreementFromJson(x: JSONObject) = CompensationAgreementV1(
        ge360Id = x.getString("ge360Id"), collaboratorGe360Id = x.getString("collaboratorGe360Id"),
        mode = CompensationMode.valueOf(x.getString("mode")),
        agreedAmountCents = x.getLong("agreedAmountCents"),
        description = x.optString("description"), currency = x.optString("currency", "EUR"),
        jobsiteGe360Id = x.optString("jobsiteGe360Id").ifBlank { null }
    )
    private fun accrualFromJson(x: JSONObject) = CompensationAccrualV1(
        ge360Id = x.getString("ge360Id"), agreementGe360Id = x.getString("agreementGe360Id"),
        amountCents = x.getLong("amountCents"),
        status = CompensationAccrualStatus.valueOf(x.getString("status")),
        periodStart = LocalDate.parse(x.getString("periodStart")),
        periodEnd = LocalDate.parse(x.getString("periodEnd")),
        description = x.optString("description")
    )
    private fun paymentFromJson(x: JSONObject) = CompensationPaymentEventV1(
        ge360Id = x.getString("ge360Id"), accrualGe360Id = x.getString("accrualGe360Id"),
        kind = CompensationPaymentKind.valueOf(x.getString("kind")),
        amountCents = x.getLong("amountCents"), recordedAt = LocalDate.parse(x.getString("recordedAt")),
        proofDocumentGe360Id = x.optString("proofDocumentGe360Id").ifBlank { null },
        financeRecordGe360Id = x.optString("financeRecordGe360Id").ifBlank { null },
        reversesPaymentGe360Id = x.optString("reversesPaymentGe360Id").ifBlank { null }
    )
    private fun <T> decodeArray(root: JSONObject, name: String, convert: (JSONObject) -> T): List<T> {
        val arr = root.getJSONArray(name)
        return (0 until arr.length()).map { convert(arr.getJSONObject(it)) }
    }

    companion object {
        const val SCHEMA = "ge360.compensi.v1"
        private const val DATABASE = "ge360_compensi_v1.db"
        private const val VERSION = 2
    }
}
