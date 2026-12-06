package it.edilmilan.ge360.preventivi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EstimateRefactoringTest {
    @Test fun storedAmountsAndVersionSurviveCodec() {
        val record = EstimateRecord(ge360Id="quote",number="P-1",clientGe360Id="client",
            jobsiteId="job",subtotal=123.45,finalTotal=111.11,calculationVersion=1,
            createdAt=100,updatedAt=200,items=mutableListOf(EstimateItem(ge360Id="line",unitPrice=12.345,total=123.45)))
        val decoded=EstimateJsonCodec.recordFromJson(JSONObject(EstimateJsonCodec.recordToJson(record).toString()))
        assertEquals(record,decoded)
    }
    @Test fun legacyCalculationVersionDefaultsToOne() {
        assertEquals(1,EstimateJsonCodec.recordFromJson(JSONObject("""{"ge360Id":"old"}""")).calculationVersion)
    }
    @Test fun unknownVersionRejected() {
        assertTrue(runCatching { EstimateJsonCodec.recordFromJson(JSONObject("""{"calculationVersion":99}""")) }.isFailure)
    }
    @Test fun documentRenderingNeverRecalculatesStoredAmounts() {
        val record=EstimateRecord(number="P-1",calculationVersion=1,subtotal=123.45,finalTotal=111.11,
            items=mutableListOf(EstimateItem(name="Lavorazione",unit="m²",quantity=2.0,unitPrice=90.0,total=123.45),
                EstimateItem(name="Opzione",optional=true,unitPrice=999.0)))
        val before=record.copy(items=record.items.map { it.copy() }.toMutableList())
        val text=EstimateDocumentFormatter.customerSummary(record)
        assertTrue(text.contains("111,11"))
        assertTrue(text.contains("123,45"))
        assertTrue(text.contains("OPZIONI NON COMPRESE NEL TOTALE"))
        assertEquals(before,record)
    }
    @Test fun nullablePricePreserved() {
        val encoded=EstimateJsonCodec.priceToJson(PriceEntry(code="x",suggestedPrice=null))
        assertTrue(encoded.isNull("suggestedPrice"))
        assertNull(EstimateJsonCodec.priceFromJson(encoded).suggestedPrice)
    }
}
