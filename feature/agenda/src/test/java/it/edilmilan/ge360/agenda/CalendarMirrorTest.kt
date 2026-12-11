package it.edilmilan.ge360.agenda

import org.junit.Assert.*
import org.junit.Test

class CalendarMirrorTest {
    private val event = AgendaEntry(kind = AgendaEntry.EVENT, title = "Test", dueAt = 3600000,
        body = "solo locale", jobsiteGe360Id = "locale")

    @Test fun exportsOnlyOpenWorkAppointments() {
        assertTrue(CalendarMirror.eligible(event))
        assertFalse(CalendarMirror.eligible(event.copy(scope = AgendaEntry.PRIVATE)))
        assertFalse(CalendarMirror.eligible(event.copy(completed = true)))
        assertFalse(CalendarMirror.eligible(event.copy(kind = AgendaEntry.NOTE)))
    }

    @Test fun publicFieldsAndIdentityAreStable() {
        val payload = CalendarMirror.event(event)
        assertEquals(setOf("summary", "start", "end", "extendedProperties"), payload.keys().asSequence().toSet())
        assertEquals(event.id, payload.getJSONObject("extendedProperties").getJSONObject("private").getString("ge360Uuid"))
        assertTrue(CalendarMirror.sameEvent(payload, CalendarMirror.event(event.copy(body = "altro"))))
        assertFalse(CalendarMirror.sameEvent(payload, CalendarMirror.event(event.copy(durationMinutes = 45))))
        assertFalse(CalendarMirror.sameEvent(payload, CalendarMirror.event(event.copy(title = "Modifica"))))
    }
}
