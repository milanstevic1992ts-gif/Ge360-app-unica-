package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class VoiceEstimateDraftTest {
    private val catalog = listOf(
        PriceEntry(code = "PAV-PIA-001", name = "Posa piastrelle", unit = "m²", suggestedPrice = 40.0),
        PriceEntry(code = "BAT-001", name = "Posa battiscopa", unit = "ml", suggestedPrice = 8.0),
        PriceEntry(code = "BAG-PIC-001", name = "Bagno piccolo completo", unit = "corpo", priceMode = "body"),
        PriceEntry(code = "BAG-GRA-001", name = "Bagno grande completo", unit = "corpo", priceMode = "body"),
        PriceEntry(code = "BAG-STD-001", name = "Bagno completo standard", unit = "corpo", priceMode = "body")
    ).let { VoiceEstimateDraft.catalog(it, StandardWorkCatalog.entries) }

    @Test fun explicitUnitAndRateAreRecognized() {
        val f = VoiceEstimateDraft.parse("stuccare 180 metri quadrati a 21 euro al metro quadrato", catalog).single()
        assertTrue("CAP-08" in f.candidateCodes)
        assertEquals(180.0, VoiceEstimateDraft.proposedQuantity(f, "m²", false)!!, 0.0)
        assertEquals(21.0, VoiceEstimateDraft.proposedPrice(f, "m²", false)!!, 0.0)
        assertNull(VoiceEstimateDraft.proposedPrice(f, "ml", false))
    }

    @Test fun splitKeepsUnknownFragmentsAndItalianDecimals() {
        val rows = VoiceEstimateDraft.parse("posare 40,5 metri quadrati di piastrelle; lavorazione sconosciuta e montare 60 metri lineari di battiscopa", catalog)
        assertEquals(3, rows.size)
        assertEquals(40.5, rows[0].quantity!!.value, 0.0)
        assertTrue(rows[1].candidateCodes.isEmpty())
        assertEquals(60.0, rows[2].quantity!!.value, 0.0)
        assertNull(rows[2].money)
    }

    @Test fun ambiguousQuantitiesAndBareRatesAreNeverGuessed() {
        val f = VoiceEstimateDraft.parse("posare 40 metri di piastrelle a 40 euro", catalog).single()
        assertNull(VoiceEstimateDraft.proposedQuantity(f, "m²", false))
        assertNull(VoiceEstimateDraft.proposedPrice(f, "m²", false))
        val multiple = VoiceEstimateDraft.parse("posare 10 m² e 20 m² di piastrelle a 40 euro al metro quadrato", catalog).single()
        assertNull(multiple.quantity)
        assertNull(VoiceEstimateDraft.parse("bagno completo a 3.200 euro", catalog).single().money)
        assertNull(VoiceEstimateDraft.parse("bagno completo a 40 euro al metro", catalog).single().money)
        assertNull(VoiceEstimateDraft.parse("bagno completo a meno 40 euro", catalog).single().money)
        assertNull(VoiceEstimateDraft.parse("posare - 40 m² di piastrelle", catalog).single().quantity)
    }

    @Test fun bathroomTotalRequiresChoiceNotAnInventedVariant() {
        val f = VoiceEstimateDraft.parse("rifare un bagno a 3200 euro", catalog).single()
        assertTrue(f.candidateCodes.containsAll(listOf("BAG-PIC-001","BAG-GRA-001","BAG-STD-001")))
        assertEquals(3200.0, VoiceEstimateDraft.proposedPrice(f, "corpo", true)!!, 0.0)
        assertNull(VoiceEstimateDraft.proposedPrice(f, "m²", false))
    }

    @Test fun reviewRequiresValidInputsAndRejectsDuplicateBatch() {
        val t = catalog.getValue("PAV-PIA-001").item
        assertTrue(runCatching { VoiceEstimateDraft.makeItem(t,t.name,"m²",false,"","40") }.isFailure)
        assertTrue(runCatching { VoiceEstimateDraft.makeItem(t,t.name,"m²",false,"10","") }.isFailure)
        val row = VoiceEstimateDraft.makeItem(t,t.name,"m²",false,"10","40")
        val record = EstimateRecord()
        assertEquals(1, VoiceEstimateDraft.validated(record,listOf(row)).size)
        assertTrue(record.items.isEmpty())
        assertTrue(runCatching { VoiceEstimateDraft.validated(record,listOf(row,row.copy(ge360Id="other"))) }.isFailure)
        assertTrue(runCatching { VoiceEstimateDraft.validated(EstimateRecord(items=mutableListOf(row)),listOf(row)) }.isFailure)
    }

    @Test fun invalidLengthIsRejectedRatherThanTruncated() {
        assertTrue(runCatching { VoiceEstimateDraft.parse("x".repeat(3001), catalog) }.isFailure)
        assertTrue(runCatching { VoiceEstimateDraft.parse(List(31) { "voce" }.joinToString(";"), catalog) }.isFailure)
    }
}
