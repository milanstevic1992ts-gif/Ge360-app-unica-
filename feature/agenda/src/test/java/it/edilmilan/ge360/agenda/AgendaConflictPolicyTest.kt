package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.clienti.ClientRecord
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AgendaConflictPolicyTest {
    private val day = LocalDate.of(2026, 12, 21)
    private fun at(d: LocalDate, h: Int, m: Int = 0) =
        d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun event(id: String, due: Long, minutes: Int = 0, repeat: String = AgendaEntry.REPEAT_NONE) =
        AgendaEntry(id = id, kind = AgendaEntry.EVENT, title = id, dueAt = due, durationMinutes = minutes, repeat = repeat)

    @Test fun onlyRealOverlapsAreReported() {
        val mine = event("mine", at(day, 10), 60)
        val others = listOf(event("before", at(day, 9), 60), event("after", at(day, 11)),
            event("inside", at(day, 10, 30)), event("long", at(day.minusDays(1), 8), 2880),
            event("done", at(day, 10)).copy(completed = true),
            event("reminder", at(day, 10)).copy(kind = AgendaEntry.TASK), mine)
        assertEquals(listOf("long", "inside"), AgendaConflictPolicy.clashes(mine, others).map { it.entry.id })
    }

    @Test fun missingDurationCountsAsHalfAnHour() {
        val mine = event("mine", at(day, 10))
        assertEquals(1, AgendaConflictPolicy.clashes(mine, listOf(event("x", at(day, 10, 29)))).size)
        assertTrue(AgendaConflictPolicy.clashes(mine, listOf(event("x", at(day, 10, 30)))).isEmpty())
    }

    @Test fun weeklyRepeatFindsALaterAppointment() {
        val mine = event("mine", at(day, 10), 60, AgendaEntry.REPEAT_WEEKLY)
        val clash = AgendaConflictPolicy.clashes(mine, listOf(event("later", at(day.plusWeeks(2), 10)))).single()
        assertEquals(at(day.plusWeeks(2), 10), clash.at)
    }

    @Test fun contactPrefersJobsiteAddressAndItsClient() {
        val book = ContactBook(
            listOf(ClientRecord(ge360Id = "c", firstName = "Anna", lastName = "Rossi", phone = "333 1234567", address = "Casa")),
            listOf(JobsiteRecord(ge360Id = "j", clientGe360Id = "c", title = "Bagno", address = "Cantiere")))
        val site = book.of("", "j")
        assertEquals("Anna Rossi · Bagno", site.summary)
        assertEquals("Cantiere", site.address)
        assertEquals("333 1234567", site.phone)
        assertEquals("Casa", book.of("c", "").address)
        assertEquals(LinkedContact(), book.of("missing", "missing"))
    }
}
