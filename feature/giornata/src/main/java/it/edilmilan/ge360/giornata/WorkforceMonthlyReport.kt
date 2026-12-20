package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** Read-only monthly view. Earned compensation, hourly estimate and cash
 * are parallel measures, never added together to manufacture a profit. */
internal object WorkforceMonthlyReport {
    private const val QTY_PREFIX = "GE360_WORKFORCE_QTY_V1|"
    fun quantityDescription(quantity: BigDecimal, rateCents: Long, label: String): String {
        PersonnelPayRules.amount(PersonnelPayType.SQUARE_METRE, rateCents, quantity)
        return QTY_PREFIX + quantity.stripTrailingZeros().toPlainString() + "|" + rateCents + "|" + label
    }

    private fun documentedQuantity(agreement: CompensationAgreementV1, accrual: CompensationAccrualV1): BigDecimal? {
        if (agreement.mode != CompensationMode.PIECEWORK || !agreement.description.startsWith(QTY_PREFIX)) return null
        return runCatching {
            val p = agreement.description.split('|', limit = 4)
            require(p.size == 4 && p[3] == accrual.description)
            val qty = BigDecimal(p[1])
            val rate = p[2].toLong()
            require(PersonnelPayRules.amount(PersonnelPayType.SQUARE_METRE, rate, qty) == accrual.amountCents &&
                agreement.agreedAmountCents == accrual.amountCents)
            qty
        }.getOrNull()
    }

    data class Row(val id: String, val label: String, val plannedMinutes: Long, val closedMinutes: Long,
        val openSessions: Int, val overlappingSessions: Int, val unratedMinutes: Long,
        val hourlyEstimateCents: Long, val accruedCents: Long, val paidOnAccrualsCents: Long,
        val incomeCents: Long, val expenseCents: Long, val documentedSquareMetres: BigDecimal,
        val measuredAccruals: Int, val accruals: Int) {
        val remainingCents get() = Math.subtractExact(accruedCents, paidOnAccrualsCents)
        val cashBalanceCents get() = Math.subtractExact(incomeCents, expenseCents)
    }
    data class Report(val month: YearMonth, val people: List<Row>, val sites: List<Row>,
        val totalAccruedCents: Long, val totalPaidOnAccrualsCents: Long,
        val unallocatedCents: Long, val monthlyIncomeCents: Long, val monthlyExpenseCents: Long,
        val unassignedSessions: Int, val invalidQuantityRecords: Int,
        val multiSiteQuantityRecords: Int)

    private class Acc(val id: String, val label: String) {
        var plan = 0L; var closed = 0L; var open = 0; var overlap = 0; var unrated = 0L; var estimate = 0L
        var accrued = 0L; var paid = 0L; var income = 0L; var expense = 0L
        var sqm = BigDecimal.ZERO; var measured = 0; var count = 0
        fun row() = Row(id,label,plan,closed,open,overlap,unrated,estimate,accrued,paid,income,expense,sqm,measured,count)
        fun addTime(session: WorkSession) {
            if (session.isRunning()) { open++; return }
            require(session.endedAt >= session.startedAt) { "Sessione con intervallo non valido" }
            val min = session.durationMinutes(session.endedAt)
            closed = Math.addExact(closed,min)
            require(session.hourlyRate.isFinite() && session.hourlyRate >= 0.0) { "Tariffa oraria non valida" }
            if (session.hourlyRate == 0.0) unrated = Math.addExact(unrated,min)
            estimate = Math.addExact(estimate,session.laborCostCents(session.endedAt))
        }
        fun addAccrual(cents: Long, quantity: BigDecimal?) {
            accrued = Math.addExact(accrued,cents); count++
            if (quantity != null) { sqm = sqm.add(quantity); measured++ }
        }
    }

    fun calculate(month: YearMonth, people: List<PersonnelRecord>, sites: Map<String,String>,
                  sessions: List<WorkSession>, assignments: List<PersonnelAssignment>,
                  agreements: List<CompensationAgreementV1>, accruals: List<CompensationAccrualV1>,
                  payments: List<CompensationPaymentEventV1>, allocations: List<CompensationJobsiteAllocationV1>,
                  finances: List<FinanceRecord>): Report {
        val start = month.atDay(1); val end = month.atEndOfMonth()
        fun inPeriod(day: LocalDate) = !day.isBefore(start) && !day.isAfter(end)
        require(people.all { it.ge360Id.isNotBlank() } && people.distinctBy { it.ge360Id }.size == people.size)
        require(agreements.distinctBy { it.ge360Id }.size == agreements.size &&
            accruals.distinctBy { it.ge360Id }.size == accruals.size &&
            payments.distinctBy { it.ge360Id }.size == payments.size &&
            allocations.distinctBy { it.ge360Id }.size == allocations.size &&
            finances.distinctBy { it.ge360Id }.size == finances.size) { "Identificativi duplicati nel report" }
        val byPerson = people.associateBy { it.ge360Id }
        val byName = people.groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val personnel = linkedMapOf<String,Acc>()
        val jobs = linkedMapOf<String,Acc>()
        fun person(id: String) = personnel.getOrPut(id) {
            Acc(id,byPerson[id]?.name ?: if (id.isBlank()) "Ore senza operatore associato" else "Operatore non disponibile (${id.takeLast(8)})")
        }
        fun site(id: String) = jobs.getOrPut(id) {
            Acc(id,sites[id] ?: if (id.isBlank()) "Senza attribuzione" else "Cantiere non disponibile (${id.takeLast(8)})")
        }
        people.filter { it.active }.forEach { person(it.ge360Id) }
        fun resolve(session: WorkSession): String = session.personnelId.ifBlank {
            byName[session.collaborator.trim().lowercase(Locale.ROOT)]?.singleOrNull()?.ge360Id.orEmpty()
        }
        var unresolved = 0
        val current = sessions.filter { inPeriod(LocalDate.parse(it.workDate)) }
        require(current.all { it.ge360Id.isNotBlank() } && current.distinctBy { it.ge360Id }.size == current.size) {
            "Sessioni con identità non valida"
        }
        current.forEach { session ->
            val id = resolve(session)
            if (id.isBlank() || id !in byPerson) unresolved++
            person(id).addTime(session)
            site(session.jobsiteId).addTime(session)
        }
        // Overlaps are signalled, not silently deleted or repaired. Hours remain
        // the recorded totals, and no productivity ratio is shown for these rows.
        current.filter { !it.isRunning() && resolve(it).isNotBlank() }.groupBy { resolve(it) }.forEach { (id, rows) ->
            var furthest: WorkSession? = null
            val overlapping = linkedMapOf<String,WorkSession>()
            rows.sortedBy { it.startedAt }.forEach { row ->
                val prior = furthest
                if (prior != null && row.startedAt < prior.endedAt) {
                    overlapping[prior.ge360Id] = prior
                    overlapping[row.ge360Id] = row
                }
                if (prior == null || row.endedAt > prior.endedAt) furthest = row
            }
            person(id).overlap += overlapping.size
            overlapping.values.forEach { site(it.jobsiteId).overlap++ }
        }
        assignments.filter { it.status != PersonnelAssignment.STATUS_CANCELLED && inPeriod(LocalDate.parse(it.workDate)) }.forEach { row ->
            require(row.plannedMinutes >= 0)
            val p = person(row.personnelId); val j = site(row.jobsiteId)
            p.plan = Math.addExact(p.plan,row.plannedMinutes.toLong())
            j.plan = Math.addExact(j.plan,row.plannedMinutes.toLong())
        }
        val byAgreement = agreements.associateBy { it.ge360Id }
        val byAccrual = accruals.associateBy { it.ge360Id }
        require(allocations.all { byAccrual[it.accrualGe360Id]?.status == CompensationAccrualStatus.CONFIRMED &&
            it.amountCents > 0 && !it.jobsiteGe360Id.isNullOrBlank() })
        // A voided accrual keeps only reversed payments: no cost, but still part of the history.
        require(payments.all { (byAccrual[it.accrualGe360Id]?.status ?: CompensationAccrualStatus.DRAFT) != CompensationAccrualStatus.DRAFT })
        val parts = allocations.groupBy { it.accrualGe360Id }
        val events = payments.groupBy { it.accrualGe360Id }
        var accrued = 0L; var paid = 0L; var unattributed = 0L; var badQty = 0; var multipleQty = 0
        accruals.filter { it.status == CompensationAccrualStatus.CONFIRMED && inPeriod(it.periodEnd) }.forEach { row ->
            val ag = byAgreement.getValue(row.agreementGe360Id)
            require(!PersonnelPayRules.isDefault(ag))
            CompensationLedgerRulesV1.validatePeriod(ag.mode,row)
            val balance = CompensationLedgerRulesV1.balance(row,events[row.ge360Id].orEmpty())
            val qty = documentedQuantity(ag,row)
            if (ag.description.startsWith(QTY_PREFIX) && qty == null) badQty++
            val p = person(ag.collaboratorGe360Id)
            p.addAccrual(row.amountCents,qty)
            p.paid = Math.addExact(p.paid,balance.paidCents)
            accrued = Math.addExact(accrued,row.amountCents); paid = Math.addExact(paid,balance.paidCents)
            val allocationsFor = parts[row.ge360Id].orEmpty()
            val remainder = CompensationLedgerRulesV1.validateAllocations(row,allocationsFor)
            val fixed = ag.jobsiteGe360Id.orEmpty()
            if (fixed.isNotBlank()) {
                require(allocationsFor.all { it.jobsiteGe360Id == fixed })
                site(fixed).addAccrual(row.amountCents,qty)
            } else {
                val bySite = allocationsFor.groupBy { requireNotNull(it.jobsiteGe360Id) }
                val uniqueQtySite = bySite.keys.singleOrNull()?.takeIf { remainder == 0L }
                if (qty != null && uniqueQtySite == null) multipleQty++
                bySite.forEach { (id, values) ->
                    site(id).addAccrual(EconomicEngine.sum(values.map { it.amountCents }),qty.takeIf { id == uniqueQtySite })
                }
                if (remainder > 0) {
                    unattributed = Math.addExact(unattributed,remainder)
                    site("").addAccrual(remainder,null)
                }
            }
        }
        // FinanceStore is the only cash source. A linked compensation payment
        // is not counted again, even if the corresponding accrual is in this month.
        var income = 0L; var expense = 0L
        finances.filter { it.scope == FinanceScope.BUSINESS && inPeriod(LocalDate.parse(it.date)) }.forEach { row ->
            val value = EconomicEngine.cents(row.amount)
            require(value >= 0) { "Movimento di cassa negativo: verificare" }
            val j = site(row.jobsiteId)
            if (row.type == FinanceType.INCOME) {
                income = Math.addExact(income,value); j.income = Math.addExact(j.income,value)
            } else {
                expense = Math.addExact(expense,value); j.expense = Math.addExact(j.expense,value)
            }
        }
        check(EconomicEngine.sum(jobs.values.map { it.accrued }) == accrued)
        return Report(month,personnel.values.map { it.row() }.sortedBy { it.label.lowercase(Locale.ITALY) },
            jobs.values.map { it.row() }.sortedByDescending { it.accruedCents },
            accrued,paid,unattributed,income,expense,unresolved,badQty,multipleQty)
    }

    fun indicativeCostPerHour(row: Row): Long? =
        if (row.closedMinutes <= 0L || row.openSessions > 0 || row.overlappingSessions > 0 || row.accruals == 0) null
        else BigDecimal.valueOf(row.accruedCents).multiply(BigDecimal.valueOf(60))
            .divide(BigDecimal.valueOf(row.closedMinutes),0,RoundingMode.HALF_UP).longValueExact()
}
