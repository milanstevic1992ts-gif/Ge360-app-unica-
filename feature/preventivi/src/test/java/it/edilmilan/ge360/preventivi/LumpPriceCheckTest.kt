package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.preventivi.LumpPriceCheck.Tone
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LumpPriceCheckTest {
    private val prices = listOf(
        PriceEntry(code = "PAV-PIA-001", name = "Posa piastrelle", unit = "m²", suggestedPrice = 40.0),
        PriceEntry(code = "PIT-BIA-001", name = "Pitturazione", unit = "m²", suggestedPrice = 10.0),
        PriceEntry(code = "BAT-001", name = "Battiscopa", unit = "ml", suggestedPrice = 8.0),
        PriceEntry(code = "TRAC-500", name = "Tracce", unit = "corpo", suggestedPrice = 500.0, priceMode = "body"))
    private fun work(code: String) = RoomLump.Work(code, StandardWorkCatalog.byCode(code)?.title ?: prices.first { it.code == code }.name)
    /** Senza servizi, per confronti completi. */
    private fun spec(vararg codes: String, area: Double = 0.0) =
        RoomLump.Spec(codes.map(::work), setup = false, waste = false, roomArea = area)

    @Test fun estimatesTheRoomFromItsFloor() {
        // 16 m²: perimetro 16, pareti 43,20, soffitto 16. Piastrelle solo a pavimento.
        val r = LumpPriceCheck.check(spec("CAP-14", "CAP-09", "CAP-18", "TRAC-500", area = 16.0), prices, emptyList(), 2000.0)
        assertEquals(16 * 40.0 + (43.2 + 16) * 10 + 16 * 8.0 + 500, r.listTotal, 0.001)
        assertTrue(r.missing.isEmpty())
        assertEquals(Tone.OK, r.tone)
        assertTrue(r.detail.contains("pareti stimate"))
        assertEquals(Tone.LOW, LumpPriceCheck.check(spec("CAP-14", area = 16.0), prices, emptyList(), 600.0).tone)
    }

    @Test fun surveyMeasuresWinOverTheTypedArea() {
        val refs = listOf(SurveySurfaceRef("p", "r", "Bagno", SurveyEstimateContract.SURFACE_FLOOR, quantity = 5.0, unit = "m²"),
            SurveySurfaceRef("p", "r", "Bagno", SurveyEstimateContract.SURFACE_WALLS, quantity = 20.0, unit = "m²"))
        val r = LumpPriceCheck.check(spec("CAP-14", area = 100.0), prices, refs, null)
        assertEquals(1000.0, r.listTotal, 0.0)
        assertEquals("€ 1.000", r.value)
        assertTrue(r.detail.contains("misure del rilievo"))
    }

    @Test fun missingPricesAreNamedAndNeverLookFine() {
        val s = RoomLump.Spec(listOf(work("CAP-14"), work("CAP-02")), roomArea = 10.0)
        val r = LumpPriceCheck.check(s, prices, emptyList(), 5000.0)
        assertEquals(Tone.PARTIAL, r.tone)
        assertEquals(listOf(RoomLump.SETUP_TITLE, StandardWorkCatalog.byCode("CAP-02")!!.title, RoomLump.WASTE_TITLE), r.missing)
        assertTrue(r.detail.contains("Non contati"))
        assertEquals(Tone.LOW, LumpPriceCheck.check(s, prices, emptyList(), 399.0).tone)
    }

    @Test fun sameWorkIsCountedOnceAndNoMeasuresAsksForThem() {
        assertEquals(400.0, LumpPriceCheck.check(spec("CAP-14", "PAV-PIA-001", area = 10.0), prices, emptyList(), null).listTotal, 0.0)
        val r = LumpPriceCheck.check(spec("CAP-14"), prices, emptyList(), 500.0)
        assertEquals(Tone.EMPTY, r.tone)
        assertTrue(r.detail.startsWith("Scrivi i m²"))
    }

    @Test fun theClientNeverSeesIt() {
        val item = RoomLump.item(spec("CAP-14", area = 16.5), "Cucina", 900.0)
        assertEquals(16.5, RoomLump.decode(item.internalNote)!!.roomArea, 0.0)
        val text = EstimateDocumentFormatter.customerItem(item)
        assertFalse(text.contains("16,5") || text.contains("16.5") || text.contains("listino", ignoreCase = true))
        assertTrue(RoomLump.areas(item).all { it == 0.0 })
    }
}
