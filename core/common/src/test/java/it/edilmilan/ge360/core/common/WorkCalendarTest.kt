package it.edilmilan.ge360.core.common

import it.edilmilan.ge360.core.common.WorkCalendar.Closure
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class WorkCalendarTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test fun onlyChristmasAndEasterAreAlwaysFree() {
        assertEquals("Natale", WorkCalendar.closureAt(d(2026, 12, 25), emptyList())?.label)
        // Pasqua 2027: 28 marzo; Pasquetta lunedi' 29.
        assertTrue(WorkCalendar.isOff(d(2027, 3, 29), emptyList()))
        listOf(d(2027, 1, 1), d(2027, 6, 2), d(2027, 11, 3), d(2028, 12, 26)).forEach { assertFalse(it.toString(), WorkCalendar.isOff(it, emptyList())) }
    }

    @Test fun ownClosuresCount() {
        val august = listOf(Closure(d(2027, 8, 9), d(2027, 8, 20), "Ferie"))
        assertTrue(WorkCalendar.isOff(d(2027, 8, 9), august) && WorkCalendar.isOff(d(2027, 8, 20), august))
        assertFalse(WorkCalendar.isOff(d(2027, 8, 23), august))
    }

    @Test fun remapKeepsTheWorkingDays() {
        val rows = listOf(Closure(d(2027, 8, 9), d(2027, 8, 13), "Ferie"))
        fun move(day: LocalDate) = WorkCalendar.remap(day, d(2027, 8, 9), { WorkCalendar.isOff(it, emptyList()) }, { WorkCalendar.isOff(it, rows) })
        assertEquals(d(2027, 8, 6), move(d(2027, 8, 6)))
        assertEquals(d(2027, 8, 16), move(d(2027, 8, 9)))
        assertEquals(d(2027, 8, 18), move(d(2027, 8, 11)))
        assertEquals(d(2027, 8, 23), move(d(2027, 8, 16)))
        // Tolte le ferie, i lavori tornano dov'erano.
        assertEquals(d(2027, 8, 11), WorkCalendar.remap(d(2027, 8, 18), d(2027, 8, 9), { WorkCalendar.isOff(it, rows) }, { WorkCalendar.isOff(it, emptyList()) }))
    }

    @Test fun closureOnAWeekendMovesNothing() {
        val rows = listOf(Closure(d(2027, 8, 14), d(2027, 8, 15), "Ferragosto"))
        val saturday = d(2027, 8, 14)
        assertEquals(saturday, WorkCalendar.remap(saturday, saturday, { WorkCalendar.isOff(it, emptyList()) }, { WorkCalendar.isOff(it, rows) }))
    }

    @Test fun suggestionsAreWorkdaysOfTheNextYear() {
        val names = WorkCalendar.suggestions(d(2026, 12, 21)).map { it.label }
        // Santo Stefano 2026 e' sabato, 25 aprile e Ferragosto 2027 domenica, 1° maggio sabato.
        assertEquals(listOf("Capodanno", "Epifania", "2 giugno", "San Francesco", "Ognissanti", "San Giusto", "Immacolata"), names)
    }

    @Test fun textSurvivesAndBadRowsAreSkipped() {
        val rows = listOf(Closure(d(2027, 8, 9), d(2027, 8, 20), "Ferie | mare"))
        assertEquals("Ferie   mare", WorkCalendar.decode(WorkCalendar.encode(rows)).single().label)
        assertEquals(1, WorkCalendar.decode("rotta\n2027-01-05|2027-01-02|x\n2027-01-01|2027-01-01|Capodanno").size)
    }
}
