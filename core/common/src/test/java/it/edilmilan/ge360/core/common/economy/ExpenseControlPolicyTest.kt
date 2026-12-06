package it.edilmilan.ge360.core.common.economy

import org.junit.Assert.*
import org.junit.Test

class ExpenseControlPolicyTest {
    private val key = ExpenseControlPolicy.Key("EXPENSE","BUSINESS","2026-12-01",10000,"materiali","job")
    @Test fun identicalBusinessFieldsWarn() { assertTrue(ExpenseControlPolicy.possibleDuplicate(key,key.copy())) }
    @Test fun otherJobOrScopeNotDuplicate() {
        assertFalse(ExpenseControlPolicy.possibleDuplicate(key,key.copy(jobsite="other")))
        assertFalse(ExpenseControlPolicy.possibleDuplicate(key,key.copy(scope="PRIVATE")))
    }
    @Test fun explicitOverrideRequired() {
        assertFalse(ExpenseControlPolicy.validOverride("ok"))
        assertTrue(ExpenseControlPolicy.validOverride("Secondo pagamento distinto"))
    }
    @Test fun generatedCompensationProtected() {
        assertTrue(ExpenseControlPolicy.generatedCompensation("ge360-compensi-payment:123"))
        assertFalse(ExpenseControlPolicy.generatedCompensation("123"))
    }
    @Test fun allocationCannotExceedCost() {
        assertEquals(300L,ExpenseControlPolicy.remainingAllocation(1000,listOf(300,400)))
        assertTrue(runCatching { ExpenseControlPolicy.remainingAllocation(100,listOf(101)) }.isFailure)
        assertTrue(runCatching { ExpenseControlPolicy.remainingAllocation(100,listOf(-1)) }.isFailure)
    }
}
