package it.edilmilan.ge360

import it.edilmilan.ge360.clienti.RelationshipRules
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class JobsiteMoneyBoardTest {
    private val today = LocalDate.of(2026, 1, 14)
    @Test fun board() {
        val b = JobsiteMoneyBoard.calculate(845000, listOf(62000L to true, -15000L to true, 200L to false), 400000, 231000)
        assertEquals(492000L, b.remaining)
        assertEquals(661000L, b.margin)
        assertEquals(-8000L, b.copy(spent = 900000).margin)
        assertNull(b.copy(quote = null).remaining)
        assertNull(b.copy(quote = null).margin)
        assertEquals(-8000L, b.copy(paid = 900000).remaining)
    }
    @Test fun preview() {
        assertEquals(RelationshipRules.Preview(82, "Caldo"), RelationshipRules.preview(72, "Caldo", "Positivo"))
        assertEquals(100, RelationshipRules.preview(99, "", "Positivo").pulse)
        assertEquals(0, RelationshipRules.preview(3, "", "Teso").pulse)
    }
    @Test fun priority() {
        val paid = LiveRules.Due("a","Chiuso",today)
        assertNull(LiveRules.highlight(listOf(paid),today))
        assertEquals("b", LiveRules.highlight(listOf(paid, LiveRules.Due("b","Da richiedere",null),
            LiveRules.Due("c","Pianificato",today.plusDays(2))),today))
    }
    @Test fun messages() {
        val text = LiveRules.sal("Laura","SAL",253500,null,null,null)
        assertEquals(listOf("2.535"), Regex("[0-9.]+[0-9]").findAll(text).map { it.value }.toList())
        assertFalse(text.contains("%"))
        val extra = LiveRules.extra("Laura","mensola","1 pz",15000,-15000,830000)
        assertTrue(extra.contains("-150") && extra.contains("8.300"))
    }
    @Test fun keysAndDates() {
        assertEquals(LiveRules.receipt("x","a"),LiveRules.receipt("x","a"))
        assertNotEquals(LiveRules.receipt("x","a"),LiveRules.receipt("x","b"))
        assertEquals("Giorno 5 di 8",LiveRules.day(today.minusDays(4),today.plusDays(3),today))
        assertTrue(LiveRules.requestHint("Anche in cucina"))
        assertFalse(LiveRules.requestHint("Stanchezza"))
    }
}
