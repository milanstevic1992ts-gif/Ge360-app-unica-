package it.edilmilan.ge360.giornata

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SmartWorkforceTest {
    private fun row(id: String, min: Long, closed: Boolean = true) = SmartWorkforce.TimeEntry(id, min, closed)
    @Test fun split550EurosAcross24And16Hours() {
        val result = SmartWorkforce.split(55000, listOf(row("a",1440),row("b",960)),listOf("a","b"))
        assertTrue(result.usable)
        assertEquals(listOf(33000L,22000L),result.shares.map { it.cents })
    }
    @Test fun centRemainderIsDeterministic() {
        val result = SmartWorkforce.split(100,listOf(row("a",1),row("b",1),row("c",1)),listOf("c","b","a"))
        assertEquals(mapOf("a" to 34L,"b" to 33L,"c" to 33L),result.shares.associate { it.siteId to it.cents })
    }
    @Test fun noSilentFallbackWhenHoursMissingOrOpen() {
        assertFalse(SmartWorkforce.split(100,emptyList(),listOf("a")).usable)
        assertFalse(SmartWorkforce.split(100,listOf(row("a",1,false)),listOf("a")).usable)
        assertFalse(SmartWorkforce.split(100,listOf(row("a",1),row("b",1)),listOf("a")).usable)
        assertFalse(SmartWorkforce.split(100,listOf(row("a",1)),listOf("a","a")).usable)
        assertFalse(SmartWorkforce.split(1,listOf(row("a",1),row("b",1)),listOf("a","b")).usable)
    }
    @Test fun largeAmountsDoNotOverflowIntermediateProducts() {
        val result = SmartWorkforce.split(Long.MAX_VALUE,listOf(row("a",Long.MAX_VALUE),row("b",Long.MAX_VALUE)),listOf("a","b"))
        assertTrue(result.usable)
        assertEquals(Long.MAX_VALUE,result.shares.sumOf { it.cents })
    }
    @Test fun futureWeeksCannotBeSuggested() {
        val today = LocalDate.parse("2026-12-10")
        assertTrue(SmartWorkforce.isReviewableWeek(today.minusDays(3),today))
        assertFalse(SmartWorkforce.isReviewableWeek(today.plusDays(4),today))
    }
}
