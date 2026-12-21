package it.edilmilan.ge360

import it.edilmilan.ge360.preventivi.SiteExtra
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SiteExtraTest {
    private val pending = SiteExtra("c", "p", "Mensola", "1.25", "m", 1002, true, "Cambio", SiteExtra.CHAT)
    @Test fun signedRoundTrip() {
        assertEquals(-1253L, pending.amount)
        assertEquals(0L, pending.confirmed)
        for (row in listOf(pending, pending.copy(confirmed = 123))) {
            assertEquals(row, SiteExtra.parse(JSONObject(row.json().toString())))
        }
    }
    @Test fun manualAgreement() {
        val added = SiteExtra("c", "p", "Nicchia", "1", "pz", 38000, false, "", "Firmato")
        assertTrue(added.confirmed > 0)
        assertEquals(38000L, added.amount)
        assertTrue(runCatching { added.copy(quantity = "-1") }.isFailure)
    }
}
