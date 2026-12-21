package it.edilmilan.ge360.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ClientJourneyPolicyTest {
    private val zone = ZoneId.of("Europe/Rome")
    private fun facts(next: Long? = null, past: Long? = null, estimates: List<String> = emptyList(),
                      open: Int = 0, closed: Int = 0) = ClientFlow.Facts(next, past, estimates, open, closed)

    @Test fun newClientAsksForAVisit() {
        val j = ClientJourneyPolicy.journey(facts())
        assertEquals(ClientJourneyPolicy.VISIT, j.current)
        assertTrue(j.canBookVisit)
    }

    @Test fun plannedVisitShowsItsDateAndHidesBooking() {
        val at = ZonedDateTime.of(2026, 12, 23, 14, 30, 0, 0, zone).toInstant().toEpochMilli()
        val j = ClientJourneyPolicy.journey(facts(next = at), zone)
        assertEquals(ClientJourneyPolicy.VISIT, j.current)
        assertFalse(j.canBookVisit)
        assertTrue(j.next, j.next.endsWith("mer 23 dic alle 14:30"))
    }

    @Test fun estimatesAndJobsitesMoveTheJourneyForward() {
        assertEquals(ClientJourneyPolicy.ESTIMATE, ClientJourneyPolicy.journey(facts(past = 1L)).current)
        assertEquals(ClientJourneyPolicy.ESTIMATE, ClientJourneyPolicy.journey(facts(estimates = listOf("Bozza"))).current)
        assertEquals("Preventivo inviato: in attesa di risposta",
            ClientJourneyPolicy.journey(facts(estimates = listOf("Bozza", "Inviato"))).next)
        assertEquals(ClientJourneyPolicy.JOBSITE, ClientJourneyPolicy.journey(facts(estimates = listOf("Accettato"))).current)
        assertEquals(ClientJourneyPolicy.JOBSITE, ClientJourneyPolicy.journey(facts(open = 1, closed = 2)).current)
        assertEquals(ClientJourneyPolicy.CLOSED, ClientJourneyPolicy.journey(facts(closed = 1)).current)
    }

    @Test fun followUpSkipsTheWeekend() {
        assertEquals(LocalDate.of(2026, 1, 8), ClientJourneyPolicy.followUpDay(LocalDate.of(2026, 1, 4)))   // dom → gio
        assertEquals(LocalDate.of(2026, 1, 12), ClientJourneyPolicy.followUpDay(LocalDate.of(2026, 1, 6)))  // mar → sab → lun
    }

    @Test fun whatsappNumberAddsItalianPrefix() {
        assertEquals("393401234567", ClientFlow.whatsappNumber("340 123 4567"))
        assertEquals("393401234567", ClientFlow.whatsappNumber("+39 340 1234567"))
        assertEquals("393401234567", ClientFlow.whatsappNumber("0039 340 1234567"))
        assertEquals("", ClientFlow.whatsappNumber("12"))
    }
}
