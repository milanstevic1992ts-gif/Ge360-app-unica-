package it.edilmilan.ge360.attrezzi

import org.junit.Assert.*
import org.junit.Test

class InventoryExpenseReconciliationTest {
    private val expense = InventoryExpenseReconciliation.Expense("expense","job",10000,"2026-12-01")
    private val movement = InventoryExpenseReconciliation.Consumption("move","job",8000)
    private val link = InventoryExpenseReconciliation.Link("link","move",expense,5000,1,"Stesso costo verificato")
    @Test fun partialOverlapBoundsKnownCosts() {
        val result = InventoryExpenseReconciliation.summarize(listOf(expense),listOf(movement),listOf(link))
        assertEquals(5000L,result.verifiedOverlap)
        assertEquals(10000L,result.lowerEstimate)
        assertEquals(13000L,result.upperEstimate)
    }
    @Test fun duplicatePairRejected() {
        assertTrue(runCatching { InventoryExpenseReconciliation.validate(link.copy(id="other"),movement,listOf(link)) }.isFailure)
    }
    @Test fun expenseCapacityCheckedAcrossMovements() {
        assertTrue(runCatching { InventoryExpenseReconciliation.validate(link.copy(id="other",movementId="m2",cents=6000),
            movement.copy(id="m2",cents=7000),listOf(link)) }.isFailure)
    }
    @Test fun consumptionCapacityCheckedAcrossExpenses() {
        assertTrue(runCatching { InventoryExpenseReconciliation.validate(link.copy(id="other",expense=expense.copy(id="e2"),cents=4000),
            movement,listOf(link)) }.isFailure)
    }
    @Test fun differentJobRejected() {
        assertTrue(runCatching { InventoryExpenseReconciliation.validate(link,movement.copy(job="other"),emptyList()) }.isFailure)
    }
    @Test fun modifiedExpenseExcludedFromOverlap() {
        val result=InventoryExpenseReconciliation.summarize(listOf(expense.copy(cents=12000)),listOf(movement),listOf(link))
        assertEquals(0L,result.verifiedOverlap)
        assertEquals(1,result.invalidLinks)
    }
    @Test fun voidedLinkReleasesCapacity() {
        val old=link.copy(voidedAt=2,voidReason="Annullamento confermato")
        InventoryExpenseReconciliation.validate(link.copy(id="new"),movement,listOf(old))
        assertEquals(0L,InventoryExpenseReconciliation.summarize(listOf(expense),listOf(movement),listOf(old)).verifiedOverlap)
    }
    @Test fun missingConsumptionIsNotReconciled() {
        val result=InventoryExpenseReconciliation.summarize(listOf(expense),emptyList(),listOf(link))
        assertEquals(1,result.invalidLinks)
        assertEquals(10000L,result.upperEstimate)
    }
}
