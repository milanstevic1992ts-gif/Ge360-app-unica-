package it.edilmilan.ge360.giornata

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class PersonnelPayRulesTest {
    @Test fun exactPieceworkAndWeeklyAmounts() {
        assertEquals(55000L, PersonnelPayRules.amount(PersonnelPayType.WEEKLY, 55000))
        assertEquals(52813L, PersonnelPayRules.amount(PersonnelPayType.SQUARE_METRE, 1250, BigDecimal("42.25")))
        assertEquals(120000L, PersonnelPayRules.amount(PersonnelPayType.BODY, 120000))
        assertTrue(runCatching { PersonnelPayRules.amount(PersonnelPayType.SQUARE_METRE, 1250, BigDecimal.ZERO) }.isFailure)
    }
    @Test fun equalSplitPreservesEveryCent() {
        assertEquals(listOf(18334L, 18333L, 18333L), PersonnelPayRules.equalSplit(55000, listOf("a", "b", "c")))
        assertTrue(runCatching { PersonnelPayRules.equalSplit(100, listOf("a","a")) }.isFailure)
        assertTrue(runCatching { PersonnelPayRules.equalSplit(1, listOf("a","b")) }.isFailure)
    }
    @Test fun latestProfileIsSeparateFromEarnedCost() {
        val old = PersonnelPayDefault("p", PersonnelPayType.WEEKLY, 50000, 1)
        val next = PersonnelPayDefault("p", PersonnelPayType.SQUARE_METRE, 1250, 2)
        val ordinary = CompensationAgreementV1("a", "p", CompensationMode.WEEKLY, 55000, "Prestazione")
        assertEquals(next, PersonnelPayRules.current(listOf(old.agreement(), ordinary, next.agreement()), "p"))
        assertNull(PersonnelPayRules.current(listOf(ordinary), "p"))
        val monday = LocalDate.parse("2026-12-07")
        assertFalse(PersonnelPayRules.weeklyExists("p", monday, listOf(old.agreement()), emptyList()))
        val accrual = CompensationAccrualV1("row", "a", 55000, CompensationAccrualStatus.CONFIRMED, monday, monday.plusDays(6))
        assertTrue(PersonnelPayRules.weeklyExists("p", monday.plusDays(3), listOf(ordinary), listOf(accrual)))
        assertFalse(PersonnelPayRules.weeklyExists("p", monday.plusDays(7), listOf(ordinary), listOf(accrual)))
    }
}
