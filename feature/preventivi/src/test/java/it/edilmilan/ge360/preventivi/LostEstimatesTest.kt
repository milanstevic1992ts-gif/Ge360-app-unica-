package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class LostEstimatesTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private fun row(id: String, client: String = id, reason: String = "", created: Long = now - 50 * day, closed: Long = now) =
        LostEstimateRow(id, "P-$id", client, "Cliente", "Bagno", EstimateStatuses.EXPIRED, 1000.0, created, closed, reason)

    @Test fun expiresOnlySentAfterThirtyDays() {
        fun expired(status: String, created: Int, updated: Int, validity: Int = 30) =
            LostEstimates.isExpired(status, now - created * day, now - updated * day, validity, now)
        assertTrue(expired(EstimateStatuses.SENT, 30, 30))
        assertFalse(expired(EstimateStatuses.SENT, 29, 29))
        // Preparato da tempo ma inviato ieri: i 30 giorni partono dall'invio.
        assertFalse(expired(EstimateStatuses.SENT, 60, 1))
        assertFalse(expired(EstimateStatuses.SENT, 40, 40, validity = 60))
        assertTrue(expired(EstimateStatuses.SENT, 10, 10, validity = 10))
        listOf(EstimateStatuses.DRAFT, EstimateStatuses.READY, EstimateStatuses.ACCEPTED, EstimateStatuses.REJECTED)
            .forEach { assertFalse(it, expired(it, 400, 400)) }
    }

    @Test fun reopeningGivesThirtyMoreDays() {
        val created = now - 45 * day
        val validity = LostEstimates.reopenedValidity(created, now)
        assertEquals(75, validity)
        assertFalse(LostEstimates.isExpired(EstimateStatuses.SENT, created, now, validity, now + 29 * day))
        assertTrue(LostEstimates.isExpired(EstimateStatuses.SENT, created, now, validity, now + 30 * day))
    }

    @Test fun whoAcceptedAnotherVariantIsNotLost() {
        val rows = listOf(row("a", client = "anna"), row("b", client = "bruno", closed = now - day), row("c", client = "", closed = now - 2 * day))
        assertEquals(listOf("b", "c"), LostEstimates.visible(rows, mapOf("anna" to now - 20 * day)).map { it.ge360Id })
        // Un lavoro fatto anni prima non nasconde il preventivo perso oggi.
        assertEquals(3, LostEstimates.visible(rows, mapOf("anna" to now - 400 * day)).size)
    }

    @Test fun reasonsKeepTheNoteAndCountTogether() {
        val text = LostEstimates.reasonText("Prezzo", " 500 €\n in meno · altrove ")
        assertEquals("Prezzo · 500 € in meno · altrove", text)
        assertEquals("Prezzo", LostEstimates.shortReason(text))
        assertEquals("500 € in meno · altrove", LostEstimates.noteOf(text))
        assertEquals("" , LostEstimates.noteOf("Tempi"))
        assertEquals("Prezzo" to 2, LostEstimates.topReason(listOf(row("a", reason = text), row("b", reason = "Prezzo"), row("c", reason = "Tempi"), row("d"))))
        assertNull(LostEstimates.topReason(listOf(row("a"))))
    }
}
