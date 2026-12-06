package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.spese.FinanceRecord
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CompensationCostReportTest {
    private val date = LocalDate.parse("2026-11-30")
    private val agreement = CompensationAgreementV1("agreement","person",CompensationMode.WEEKLY,100000,"week")
    private val accrual = CompensationAccrualV1("accrual","agreement",100000,
        CompensationAccrualStatus.CONFIRMED,date,date.plusDays(6))
    private val payment = CompensationPaymentEventV1("payment","accrual",CompensationPaymentKind.PAYMENT,
        30000,date,financeRecordGe360Id="expense")
    private val expense = FinanceRecord(ge360Id="expense",amount=300.0,date=date.toString(),jobsiteId="A")
    private fun allocation(id:String, job:String, cents:Long) =
        CompensationStore.Allocation(id,"accrual",job,cents,1,"Ripartizione verificata")
    private fun report(ag:CompensationAgreementV1=agreement, pay:List<CompensationPaymentEventV1> = listOf(payment),
                       rows:List<CompensationStore.Allocation> = listOf(allocation("one","A",60000),allocation("two","B",20000)),
                       expenses:List<FinanceRecord> = listOf(expense)) =
        CompensationCostReport.calculate("A",listOf(ag),listOf(accrual),pay,rows,expenses)
    @Test fun splitAccrualAndCashRemainSeparate() {
        val report = report()
        assertEquals(60000L,report.attributedCents)
        assertEquals(30000L,report.verifiedCashCents)
        assertEquals(20000L,report.unallocatedCents)
        assertEquals(0,report.pendingLinks)
    }
    @Test fun fixedJobDoesNotAddExplicitAllocationTwice() {
        val report = report(ag=agreement.copy(jobsiteGe360Id="A"),rows=listOf(allocation("one","A",60000)))
        assertEquals(100000L,report.attributedCents)
        assertEquals(0L,report.unallocatedCents)
    }
    @Test fun changedExpenseIsNotVerifiedCash() {
        val report = report(expenses=listOf(expense.copy(amount=299.0)))
        assertEquals(0L,report.verifiedCashCents)
        assertEquals(1,report.pendingLinks)
    }
    @Test fun reversedPaymentNotCountedAsReconciledCash() {
        val reversal = CompensationPaymentEventV1("reverse","accrual",CompensationPaymentKind.REVERSAL,
            30000,date.plusDays(1),reversesPaymentGe360Id="payment")
        assertEquals(0L,report(pay=listOf(payment,reversal)).verifiedCashCents)
    }
    @Test fun excessAllocationRejected() {
        assertTrue(runCatching { report(rows=listOf(allocation("one","A",100001))) }.isFailure)
    }
    @Test fun duplicateFinanceReferenceRejected() {
        assertTrue(runCatching { report(pay=listOf(payment,payment.copy(ge360Id="other"))) }.isFailure)
    }
}
