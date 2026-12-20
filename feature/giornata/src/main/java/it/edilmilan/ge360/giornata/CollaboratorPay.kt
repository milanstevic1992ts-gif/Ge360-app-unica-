package it.edilmilan.ge360.giornata

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.ExpenseControlPolicy
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import it.edilmilan.ge360.spese.FireflyFinanceSync
import it.edilmilan.ge360.spese.PossibleDuplicateExpense
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** IN_PROGRESS: the month is not over yet. DUE: it is over and not settled. */
internal enum class MonthPayState { IN_PROGRESS, DUE, PAID }

/**
 * Fixed monthly pay. Every advance is its own expense in Spese; the month is settled when the
 * payments reach the agreed amount or when the operator closes it with a lower one.
 */
internal object MonthlyPay {
    data class Month(val month: YearMonth, val dueCents: Long, val paidCents: Long,
                     val lastPaid: String, val state: MonthPayState) {
        val remainingCents: Long get() = maxOf(0L, dueCents - paidCents)
    }

    private const val PAYMENT_PREFIX = "monthly-pay:"
    private const val MONTHS_BACK = 3L
    private const val SETTLED = "saldo"
    private const val ADVANCE = "acconto"
    private val generatedNote = Regex("^.* · paga mensile · [^·]+ · ($SETTLED|$ADVANCE)(?: · (.*))?$", RegexOption.DOT_MATCHES_ALL)

    fun label(month: YearMonth): String =
        month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALY))

    fun ownedBy(record: FinanceRecord, person: PersonnelRecord): Boolean = person.ge360Id.isNotBlank() &&
        record.type == FinanceType.EXPENSE && record.ge360Id.startsWith("$PAYMENT_PREFIX${person.ge360Id}:")

    /** Identifier: prefix, person, year-month, payment. */
    fun monthOf(record: FinanceRecord): YearMonth? = record.ge360Id.takeIf { it.startsWith(PAYMENT_PREFIX) }
        ?.substringBeforeLast(':')?.substringAfterLast(':')?.let { runCatching { YearMonth.parse(it) }.getOrNull() }

    fun settles(record: FinanceRecord): Boolean = generatedNote.find(record.note)?.groupValues?.get(1) == SETTLED

    fun userNote(record: FinanceRecord): String = generatedNote.find(record.note)?.groupValues?.get(2).orEmpty()

    fun month(month: YearMonth, dueCents: Long, payments: List<FinanceRecord>, today: LocalDate): Month {
        val own = payments.filter { monthOf(it) == month }
        val paid = EconomicEngine.sum(own.map { EconomicEngine.cents(it.amount) })
        val state = when {
            own.any { settles(it) } || paid >= dueCents -> MonthPayState.PAID
            today.isBefore(month.atEndOfMonth()) -> MonthPayState.IN_PROGRESS
            else -> MonthPayState.DUE
        }
        return Month(month, dueCents, paid, own.maxOfOrNull { it.date }.orEmpty(), state)
    }

    /** Current month plus the past ones still open, oldest first. Months before the agreement are never requested. */
    fun open(person: PersonnelRecord, profile: PersonnelPayDefault?, since: LocalDate?,
             expenses: List<FinanceRecord>, today: LocalDate): List<Month> {
        if (!person.active || profile == null || profile.type != PersonnelPayType.MONTHLY) return emptyList()
        val payments = expenses.filter { ownedBy(it, person) }
        val current = YearMonth.from(today)
        val past = (MONTHS_BACK downTo 1L).map { current.minusMonths(it) }
            .filter { month -> (since != null && !since.isAfter(month.atEndOfMonth())) || payments.any { monthOf(it) == month } }
            .map { month(it, profile.rateCents, payments, today) }
            .filter { it.state != MonthPayState.PAID }
        return past + month(current, profile.rateCents, payments, today)
    }

    fun savePayment(finance: FinanceStore, person: PersonnelRecord, month: YearMonth, cents: Long, note: String,
                    date: LocalDate, settled: Boolean, category: String, existing: FinanceRecord?, duplicateReason: String?) {
        require(person.ge360Id.isNotBlank() && cents > 0) { "Importo non valido" }
        require(existing == null || (ownedBy(existing, person) && monthOf(existing) == month)) { "Pagamento di un altro mese" }
        val record = (existing ?: FinanceRecord(
            ge360Id = "$PAYMENT_PREFIX${person.ge360Id}:$month:${UUID.randomUUID()}",
            type = FinanceType.EXPENSE, scope = FinanceScope.BUSINESS, category = category
        )).copy(
            amount = EconomicEngine.euroDouble(cents), date = date.toString(),
            note = "${person.name} · paga mensile · ${label(month)} · ${if (settled) SETTLED else ADVANCE}" +
                if (note.isBlank()) "" else " · ${note.trim()}"
        )
        finance.save(record, duplicateReason)
    }
}

/** Square metres typed by hand. "1.200" could be 1,2 or 1200: better to ask than to guess. */
internal object SquareMetres {
    private val accepted = Regex("^\\d{1,6}([.,]\\d{1,2})?$")
    fun parse(raw: String): BigDecimal? = raw.trim().takeIf { accepted.matches(it) }
        ?.replace(',', '.')?.let { BigDecimal(it) }?.takeIf { it.signum() > 0 }
    fun format(value: BigDecimal): String = value.stripTrailingZeros().toPlainString().replace('.', ',')
}

/**
 * Work paid by the square metre or by the job. The earned amount stays in Compensi, every payment
 * is written there and in Spese with one linked identifier, so it is never counted twice.
 */
internal object PieceworkPay {
    data class Work(val accrual: CompensationAccrualV1, val jobsiteId: String, val paidCents: Long, val remainingCents: Long)

    fun works(personId: String, agreements: List<CompensationAgreementV1>, accruals: List<CompensationAccrualV1>,
              balance: (CompensationAccrualV1) -> CompensationBalanceV1): List<Work> {
        val own = agreements.filter { it.collaboratorGe360Id == personId && it.mode == CompensationMode.PIECEWORK }
            .associateBy { it.ge360Id }
        return accruals.filter { it.agreementGe360Id in own && it.status == CompensationAccrualStatus.CONFIRMED }.map { row ->
            val settlement = balance(row)
            Work(row, own.getValue(row.agreementGe360Id).jobsiteGe360Id.orEmpty(), settlement.paidCents, settlement.remainingCents)
        }.sortedByDescending { it.accrual.periodStart }
    }

    fun build(personId: String, type: PersonnelPayType, rateCents: Long, quantity: BigDecimal?, note: String,
              jobsiteId: String, date: LocalDate, rateLabel: String): Pair<CompensationAgreementV1, CompensationAccrualV1> {
        require(type.mode == CompensationMode.PIECEWORK && type != PersonnelPayType.MONTHLY) { "Paga non a cottimo" }
        require(note.isNotBlank()) { "Descrivi il lavoro, per esempio posa piastrelle bagno" }
        val amount = PersonnelPayRules.amount(type, rateCents, quantity)
        val square = type == PersonnelPayType.SQUARE_METRE
        val label = (if (square) "${SquareMetres.format(requireNotNull(quantity))} m² × $rateLabel/m²" else "A corpo") + " · ${note.trim()}"
        val agreement = CompensationAgreementV1(UUID.randomUUID().toString(), personId, type.mode, amount,
            if (square) WorkforceMonthlyReport.quantityDescription(requireNotNull(quantity), rateCents, label) else label,
            jobsiteGe360Id = jobsiteId.ifBlank { null })
        return agreement to CompensationAccrualV1(UUID.randomUUID().toString(), agreement.ge360Id, amount,
            CompensationAccrualStatus.CONFIRMED, date, date, label)
    }

    /** Safe to repeat with the same [paymentId]: whatever was already written is not written again. */
    fun pay(context: Context, person: PersonnelRecord, accrual: CompensationAccrualV1, cents: Long, date: LocalDate,
            note: String, paymentId: String, duplicateReason: String?) {
        CompensationStore(context).use { ledger -> FinanceStore(context).use { finance -> JobsiteStore(context).use { jobs ->
            val events = ledger.payments()
            require(events.none { it.kind == CompensationPaymentKind.REVERSAL && it.reversesPaymentGe360Id == paymentId }) {
                "Un pagamento già stornato non può essere associato a Spese"
            }
            val recorded = events.singleOrNull { it.ge360Id == paymentId }
            val payment = recorded ?: CompensationPaymentEventV1(paymentId, accrual.ge360Id, CompensationPaymentKind.PAYMENT, cents, date)
            require(payment.amountCents == cents && payment.recordedAt == date) {
                "Pagamento già registrato con altri dati: chiudi e ricontrolla"
            }
            val expense = expense(ledger, jobs, person, accrual, payment, note)
            val missing = finance.getByGe360Id(expense.ge360Id) == null
            if (missing && duplicateReason == null) {
                // Ask before touching either archive.
                val similar = finance.possibleDuplicates(expense)
                if (similar > 0) throw PossibleDuplicateExpense(similar)
            }
            if (recorded == null) {
                val left = ledger.balance(ledger.accruals().single { it.ge360Id == accrual.ge360Id }).remainingCents
                require(cents <= left) { "Importo superiore a quanto resta da pagare" }
                ledger.recordPayment(payment)
            }
            if (missing) finance.save(expense, duplicateReason)
            ledger.linkFinanceRecord(paymentId, finance.getByGe360Id(expense.ge360Id) ?: error("Uscita non trovata in Spese"))
        } } }
    }

    private fun expense(ledger: CompensationStore, jobs: JobsiteStore, person: PersonnelRecord, accrual: CompensationAccrualV1,
                        payment: CompensationPaymentEventV1, note: String): FinanceRecord {
        val fixed = ledger.agreements().single { it.ge360Id == accrual.agreementGe360Id }.jobsiteGe360Id.orEmpty()
        val shares = ledger.allocations().filter { it.accrualId == accrual.ge360Id }
        // One expense has one jobsite: a cost split over several ones stays without.
        val jobsiteId = fixed.ifBlank {
            shares.map { it.jobsiteId }.distinct().singleOrNull()
                ?.takeIf { EconomicEngine.sum(shares.map { share -> share.cents }) == accrual.amountCents }.orEmpty()
        }
        val job = jobsiteId.takeIf { it.isNotBlank() }?.let { jobs.getByGe360Id(it) }
        return FinanceRecord(
            ge360Id = ExpenseControlPolicy.COMPENSATION_PREFIX + payment.ge360Id,
            type = FinanceType.EXPENSE, scope = FinanceScope.BUSINESS,
            amount = EconomicEngine.euroDouble(payment.amountCents), category = CollaboratorPolicy.category(person),
            date = payment.recordedAt.toString(),
            note = listOf(person.name, accrual.description, note.trim()).filter { it.isNotBlank() }.joinToString(" · "),
            jobsiteId = jobsiteId, jobsiteCode = job?.code.orEmpty(), jobsiteTitle = job?.displayTitle().orEmpty()
        )
    }

    /** Valid payments of the ledger that never reached Spese. */
    fun unregistered(events: List<CompensationPaymentEventV1>): List<CompensationPaymentEventV1> {
        val reversed = events.mapNotNull { it.reversesPaymentGe360Id }.toSet()
        return events.filter { it.kind == CompensationPaymentKind.PAYMENT && it.ge360Id !in reversed && it.financeRecordGe360Id.isNullOrBlank() }
    }

    data class Recovery(val registered: Int, val toCheck: Int)

    /** Brings old payments into Spese. One that looks like an expense already there is left to the operator. */
    fun registerMissing(context: Context): Recovery {
        val people = DailyStore(context).use { it.personnel(false) }.associateBy { it.ge360Id }
        var registered = 0
        var toCheck = 0
        CompensationStore(context).use { ledger ->
            val accruals = ledger.accruals().associateBy { it.ge360Id }
            val agreements = ledger.agreements().associateBy { it.ge360Id }
            unregistered(ledger.payments()).forEach { payment ->
                val accrual = accruals.getValue(payment.accrualGe360Id)
                val agreement = agreements.getValue(accrual.agreementGe360Id)
                val person = people[agreement.collaboratorGe360Id] ?: PersonnelRecord(name = "Collaboratore")
                val used = ledger.payments().mapNotNull { it.financeRecordGe360Id }.toSet()
                // Its own expense may already exist after an interrupted write: that one is simply linked.
                val similar = CompensationFinanceReconciliation.matching(payment, agreement.jobsiteGe360Id,
                    FinanceStore(context).use { it.all() }, used).any { it.ge360Id != ExpenseControlPolicy.COMPENSATION_PREFIX + payment.ge360Id }
                val done = !similar && runCatching {
                    pay(context, person, accrual, payment.amountCents, payment.recordedAt, "", payment.ge360Id, null)
                }.isSuccess
                if (done) registered++ else toCheck++
            }
        }
        return Recovery(registered, toCheck)
    }

    fun recoveryMessage(result: Recovery): String = "Registrati in Spese: ${result.registered}" + if (result.toCheck == 0) "" else
        ". Da controllare: ${result.toCheck}, perché somigliano a uscite già presenti. Aprili in Paghe e cottimi"

    /** Cancels one payment made here: reversal in Compensi, then removal from Spese. Safe to repeat. */
    fun cancel(context: Context, paymentId: String) {
        CompensationStore(context).use { it.reverseGeneratedPayment(paymentId) }
        FinanceStore(context).use { finance ->
            val fireflyId = finance.getByGe360Id(ExpenseControlPolicy.COMPENSATION_PREFIX + paymentId)?.fireflyId.orEmpty()
            finance.deleteReversedCompensation(paymentId)
            FireflyFinanceSync.deleteAsync(context, fireflyId)
        }
    }

    fun paymentOf(expenseId: String): String? =
        expenseId.takeIf { ExpenseControlPolicy.generatedCompensation(it) }?.removePrefix(ExpenseControlPolicy.COMPENSATION_PREFIX)
}
