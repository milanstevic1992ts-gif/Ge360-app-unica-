package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.ExpenseControlPolicy
import it.edilmilan.ge360.spese.FinanceRecord

/** Accrual and cash are distinct measures. Never add this report to an hourly
 * estimate or assume that a same-date expense is the same payment. */
object CompensationCostReport {
    data class Report(val attributedCents: Long, val verifiedCashCents: Long,
                      val pendingLinks: Int, val unallocatedCents: Long)
    fun calculate(jobsite: String, agreements: List<CompensationAgreementV1>,
                  accruals: List<CompensationAccrualV1>,
                  payments: List<CompensationPaymentEventV1>,
                  allocations: List<CompensationStore.Allocation>,
                  finances: List<FinanceRecord>): Report {
        require(jobsite.isNotBlank())
        require(agreements.distinctBy { it.ge360Id }.size == agreements.size &&
            accruals.distinctBy { it.ge360Id }.size == accruals.size &&
            payments.distinctBy { it.ge360Id }.size == payments.size &&
            allocations.distinctBy { it.uuid }.size == allocations.size &&
            finances.distinctBy { it.ge360Id }.size == finances.size) { "Identificativi duplicati nel report" }
        val financeIds = payments.filter { it.kind == CompensationPaymentKind.PAYMENT }
            .mapNotNull { it.financeRecordGe360Id?.takeIf(String::isNotBlank) }
        require(financeIds.distinct().size == financeIds.size) { "Movimento Spese collegato più volte" }
        val confirmed=accruals.filter { it.status == CompensationAccrualStatus.CONFIRMED }
        val confirmedIds=confirmed.map { it.ge360Id }.toSet()
        require(allocations.all { it.accrualId in confirmedIds })
        // A voided accrual keeps its reversed payments in the history: they carry no cost.
        val accrualIds=accruals.map { it.ge360Id }.toSet()
        require(payments.all { it.accrualGe360Id in accrualIds })
        val allocationsByAccrual=allocations.groupBy { it.accrualId }
        val paymentsByAccrual=payments.groupBy { it.accrualGe360Id }
        val byAgreement = agreements.associateBy { it.ge360Id }
        val byFinance = finances.associateBy { it.ge360Id }
        val reversed = payments.mapNotNull { it.reversesPaymentGe360Id }.toSet()
        var attributed = 0L
        var unallocated = 0L
        var verified = 0L
        var pending = 0
        confirmed.forEach { accrual ->
            val agreement = byAgreement.getValue(accrual.agreementGe360Id)
            val rows = allocationsByAccrual[accrual.ge360Id].orEmpty()
            val remainder = ExpenseControlPolicy.remainingAllocation(accrual.amountCents, rows.map { it.cents })
            val fixed = agreement.jobsiteGe360Id.orEmpty()
            require(fixed.isBlank() || rows.all { it.jobsiteId == fixed })
            val share = if (fixed == jobsite) accrual.amountCents
                else if (fixed.isBlank()) EconomicEngine.sum(rows.filter { it.jobsiteId == jobsite }.map { it.cents })
                else 0L
            attributed = Math.addExact(attributed, share)
            if (fixed.isBlank()) unallocated = Math.addExact(unallocated, remainder)
            val events = paymentsByAccrual[accrual.ge360Id].orEmpty()
            CompensationLedgerRulesV1.balance(accrual, events)
            events.filter { it.kind == CompensationPaymentKind.PAYMENT && it.ge360Id !in reversed }.forEach { payment ->
                val finance = byFinance[payment.financeRecordGe360Id]
                val valid = CompensationFinanceReconciliation.linkedFinanceValid(payment, finance, agreement.jobsiteGe360Id)
                if (valid && finance?.jobsiteId == jobsite)
                    verified = Math.addExact(verified,payment.amountCents)
                else if (share > 0L && (!valid || finance?.jobsiteId != jobsite)) pending++
            }
        }
        return Report(attributed,verified,pending,unallocated)
    }
}
