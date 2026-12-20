package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteDocumentEventsTest {
    private val hash = "a".repeat(64)

    private fun fir(number: String = "FIR-001", date: String = "2026-12-17", fingerprint: String = hash) =
        SiteDocumentEvent(
            id = "doc-1",
            jobsiteId = "cantiere-via-cantu",
            type = SiteDocumentEvent.TYPE_FIR,
            documentNumber = number,
            issuedOn = date,
            supplierOrProducer = "Impresa demolizioni",
            cerCode = "17 09 04",
            lines = listOf(DocumentLine("Macerie miste", 2.5, "t")),
            fingerprint = fingerprint,
            recordedAt = 1_000L
        )

    @Test
    fun documentSurvivesJsonRoundTrip() {
        val original = listOf(fir())
        assertEquals(original, SiteDocumentEvent.listFromJson(SiteDocumentEvent.listToJson(original)))
    }

    @Test
    fun badFingerprintOrDateIsRejected() {
        assertTrue(fir().valid())
        assertFalse(fir(fingerprint = "non-un-hash").valid())
        assertFalse(fir(date = "17/12/2026").valid())
    }

    @Test
    fun brokenEntryIsSkippedAndOthersKept() {
        val good = SiteDocumentEvent.listToJson(listOf(fir())).dropLast(1)
        val parsed = SiteDocumentEvent.listFromJson("$good,{\"id\":\"rotto\"}]")
        assertEquals(1, parsed.size)
    }
}
