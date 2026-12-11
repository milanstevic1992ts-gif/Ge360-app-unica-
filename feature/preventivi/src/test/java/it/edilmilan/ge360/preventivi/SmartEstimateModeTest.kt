package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class SmartEstimateModeTest {
    @Test fun measuredDraftAndLumpDraftRemainSeparate() {
        val mode = SmartEstimateMode(EstimateItem(unit = "m²", priceMode = "unit"), "40")
        assertFalse(mode.body)
        assertEquals("", mode.switchTo(true, "40"))
        assertTrue(mode.body)
        assertEquals("40", mode.switchTo(false, "3500"))
        assertEquals("3500", mode.switchTo(true, "42"))
    }

    @Test fun legacyLumpDoesNotBecomeRate() {
        val mode = SmartEstimateMode(EstimateItem(unit = "forfait", priceMode = "unit"), "3500")
        assertTrue(mode.body)
        assertEquals("", mode.switchTo(false, "3500"))
        assertEquals("3500", mode.switchTo(true, "40"))
    }

    @Test fun mixedEstimateUsesExistingEconomicEngine() {
        val body = EstimateItem(name = "Bagno", unit = "corpo", priceMode = "body", unitPrice = 3500.0)
        val measured = EstimateItem(name = "Piastrelle", quantity = 25.0, unit = "m²", unitPrice = 40.0)
        val quote = EstimateRecord(items = mutableListOf(body, measured))
        assertEquals(4500.0, recalculateEstimate(quote).finalTotal, 0.0001)
        assertEquals(3500.0, body.total, 0.0001)
        assertEquals(1000.0, measured.total, 0.0001)
        assertEquals(3500.0, calculateItemTotal(body.copy(quantity = 99.0)), 0.0001)
        assertEquals(0.0, calculateItemTotal(body.copy(optional = true)), 0.0001)
    }

    @Test fun mixedQuoteRoundTripPreservesIdentityAmountsAndPricingMode() {
        val quote = EstimateRecord(ge360Id = "quote", jobsiteId = "jobsite",
            items = mutableListOf(
                EstimateItem(ge360Id = "bath", name = "Bagno", unit = "corpo", priceMode = "body", unitPrice = 3500.0),
                EstimateItem(ge360Id = "tiles", name = "Piastrelle", quantity = 25.0, unit = "m²", unitPrice = 40.0)
            ))
        recalculateEstimate(quote)
        val restored = EstimateJsonCodec.recordFromJson(org.json.JSONObject(EstimateJsonCodec.recordToJson(quote).toString()))
        assertEquals(quote, restored)
        val pdf = EstimatePdfPolicy.content(restored, unsaved = false).body
        val bodyText = pdf.lines().first { it.contains("Bagno") }
        val measuredText = pdf.lines().first { it.contains("Piastrelle") }
        assertFalse(bodyText.contains("×"))
        assertTrue(bodyText.contains("500,00"))
        assertTrue(measuredText.contains("25 m² ×"))
        assertTrue(pdf.contains("500,00"))
        assertEquals(quote, restored)
    }

    @Test fun acceptedSnapshotRetainsModeAndIdentity() {
        val quote = EstimateRecord(ge360Id = "quote", jobsiteId = "jobsite",
            status = EstimateStatuses.ACCEPTED, items = mutableListOf(
                EstimateItem(ge360Id = "bath", name = "Bagno", unit = "corpo", priceMode = "body", unitPrice = 3500.0),
                EstimateItem(ge360Id = "tiles", name = "Piastrelle", quantity = 25.0, unit = "m²", unitPrice = 40.0)
            ))
        recalculateEstimate(quote)
        val snapshot = org.json.JSONObject(EstimateLifecycleStore.snapshotJson(quote))
        val rows = snapshot.getJSONArray("items")
        assertEquals("body", rows.getJSONObject(0).getString("priceMode"))
        assertEquals("unit", rows.getJSONObject(1).getString("priceMode"))
        assertTrue(EstimateIntegrityPolicy.protected(quote.status, true))
        assertFalse(EstimateIntegrityPolicy.mayWrite(quote.status, quote.status, true, false))
    }
}
