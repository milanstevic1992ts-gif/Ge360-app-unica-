package it.edilmilan.ge360.giornata

import org.junit.Assert.*
import org.junit.Test
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class WorkforceMonthlyReportTest {
    private val month = YearMonth.of(2026,12)
    private val day = LocalDate.parse("2026-12-10")
    private val person = PersonnelRecord(ge360Id="p",name="Operaio")
    private val sites = mapOf("a" to "A","b" to "B")
    private val agreement = CompensationAgreementV1("ag","p",CompensationMode.PIECEWORK,55000,"Lavoro")
    private val accrual = CompensationAccrualV1("ac","ag",55000,CompensationAccrualStatus.CONFIRMED,day,day,"Lavoro")
    private fun time(id:String,site:String,start:Long,end:Long) = WorkSession(ge360Id=id,personnelId="p",
        jobsiteId=site,workDate=day.toString(),hourlyRate=10.0,startedAt=start,endedAt=end)
    private fun report(times:List<WorkSession> = emptyList(), ag:CompensationAgreementV1 = agreement,
        ac:CompensationAccrualV1 = accrual, parts:List<CompensationJobsiteAllocationV1> = emptyList(),
        pay:List<CompensationPaymentEventV1> = emptyList(), cash:List<FinanceRecord> = emptyList(),
        plans:List<PersonnelAssignment> = emptyList()) =
        WorkforceMonthlyReport.calculate(month,listOf(person),sites,times,plans,listOf(ag),listOf(ac),pay,parts,cash)

    @Test fun splitAccrualAndCashStayDistinct() {
        val payment = CompensationPaymentEventV1("pay","ac",CompensationPaymentKind.PAYMENT,20000,day,financeRecordGe360Id="f")
        val expense = FinanceRecord(ge360Id="f",date=day.toString(),jobsiteId="a",amount=200.0)
        val income = FinanceRecord(ge360Id="i",date=day.toString(),jobsiteId="a",amount=1000.0,type=FinanceType.INCOME)
        val privateCost = FinanceRecord(ge360Id="x",date=day.toString(),jobsiteId="a",amount=999.0,scope=FinanceScope.PRIVATE)
        val r = report(parts=listOf(CompensationJobsiteAllocationV1("one","ac","a",33000),
            CompensationJobsiteAllocationV1("two","ac","b",22000)),pay=listOf(payment),cash=listOf(expense,income,privateCost))
        assertEquals(55000L,r.totalAccruedCents)
        assertEquals(20000L,r.totalPaidOnAccrualsCents)
        assertEquals(35000L,r.people.single().remainingCents)
        assertEquals(20000L,r.monthlyExpenseCents)
        assertEquals(80000L,r.sites.first { it.id=="a" }.cashBalanceCents)
        assertEquals(33000L,r.sites.first { it.id=="a" }.accruedCents)
        assertEquals(0L,r.unallocatedCents)
    }

    @Test fun fixedSiteIsNotCountedTwiceAndUnallocatedStaysVisible() {
        val r = report(ag=agreement.copy(jobsiteGe360Id="a"),
            parts=listOf(CompensationJobsiteAllocationV1("one","ac","a",30000)))
        assertEquals(55000L,r.sites.single().accruedCents)
        assertEquals(0L,r.unallocatedCents)
        assertEquals(55000L,report().unallocatedCents)
    }

    @Test fun monthUsesPeriodEndNotPaymentDate() {
        val start=LocalDate.parse("2026-11-30")
        val ag=agreement.copy(mode=CompensationMode.WEEKLY)
        val row=accrual.copy(periodStart=start,periodEnd=start.plusDays(6))
        assertEquals(55000L,report(ag=ag,ac=row).totalAccruedCents)
        assertEquals(0L,report(ac=accrual.copy(periodStart=start,periodEnd=start)).totalAccruedCents)
    }

    @Test fun actualTimeAndPlanningSeparateAndOverlapSuppressesRatio() {
        val rows=listOf(time("s1","a",60000,3660000),time("s2","b",1800000,5400000),time("s3","a",6000000,0))
        val plan=PersonnelAssignment(ge360Id="plan",personnelId="p",jobsiteId="a",workDate=day.toString(),plannedMinutes=480)
        val result=report(times=rows,plans=listOf(plan))
        val r=result.people.single()
        assertEquals(120L,r.closedMinutes)
        assertEquals(480L,r.plannedMinutes)
        assertEquals(1,r.openSessions)
        assertEquals(2,r.overlappingSessions)
        assertTrue(result.sites.filter { it.id in setOf("a","b") }.all { it.overlappingSessions == 1 })
        assertNull(WorkforceMonthlyReport.indicativeCostPerHour(r))
    }

    @Test fun documentedQuantityOnlyFromConsistentSnapshotAndNotSplitByMoney() {
        val label="50 m²"
        val ag=agreement.copy(description=WorkforceMonthlyReport.quantityDescription(BigDecimal("50"),1100,label))
        val ac=accrual.copy(description=label)
        val r=report(ag=ag,ac=ac,parts=listOf(CompensationJobsiteAllocationV1("one","ac","a",33000),
            CompensationJobsiteAllocationV1("two","ac","b",22000)))
        assertEquals(0,r.people.single().documentedSquareMetres.compareTo(BigDecimal("50")))
        assertTrue(r.sites.all { it.measuredAccruals==0 })
        assertEquals(1,r.multiSiteQuantityRecords)
        assertEquals(0,report().people.single().measuredAccruals)
        assertEquals(1,report(ag=ag,ac=ac.copy(amountCents=54000)).invalidQuantityRecords)
    }

    @Test fun rejectExcessAllocationAndDuplicateIdentity() {
        assertTrue(runCatching { report(parts=listOf(CompensationJobsiteAllocationV1("one","ac","a",55001))) }.isFailure)
        val t=time("s","a",60000,3660000)
        assertTrue(runCatching { report(times=listOf(t,t)) }.isFailure)
    }
}
