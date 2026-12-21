package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BathroomTemplateTest {
    private val base = BathroomTemplate.Options()

    @Test fun defaultBathroomHasFourteenVoicesAndExcludesTrades() {
        val text = BathroomTemplate.description(base)
        assertEquals(14, BathroomTemplate.voices(base).size)
        assertTrue(text.contains("1. Allestimento del cantiere."))
        assertTrue(text.contains("14. Smaltimento dei rifiuti delle lavorazioni."))
        assertTrue(text.contains("tappi di sicurezza"))
        assertTrue(text.contains("Si rimuove la vasca"))
        assertTrue(text.endsWith("Sono esclusi gli interventi dell'idraulico e dell'elettricista, la fornitura di piastrelle e sanitari e la cassetta di scarico."))
    }

    @Test fun showerReplacesBathText() {
        val text = BathroomTemplate.description(base.copy(wetArea = BathroomTemplate.WetArea.SHOWER))
        assertTrue(text.contains("Smontaggio di sanitari, accessori e piatto doccia"))
        assertTrue(text.contains("Si rimuove il piatto doccia"))
        assertFalse(text.contains("Si rimuove la vasca"))
    }

    @Test fun tradesTurnOnAsVoicesAndLeaveTheNote() {
        val o = base.copy(plumbing = true, electrical = true)
        val titles = BathroomTemplate.voices(o).map { it.first }
        assertEquals(16, titles.size)
        assertEquals("Impianto idraulico", titles[4])
        assertEquals("Impianto elettrico", titles[5])
        assertEquals("Chiusura delle tracce dopo il rifacimento dell'impianto idraulico", titles[6])
        assertEquals("Allestimento, smaltimenti, trasporti e pulizia sono compresi nel prezzo. " +
            "Sono esclusi la fornitura di piastrelle e sanitari e la cassetta di scarico.", BathroomTemplate.exclusionNote(o))
        assertTrue(BathroomTemplate.exclusionNote(base.copy(electrical = true)).contains("gli interventi dell'idraulico,"))
    }

    @Test fun optionalsStayOutOfTheTotal() {
        val r = EstimateRecord(items = mutableListOf(EstimateItem(ge360Id = "altro", name = "Voce mia", unitPrice = 100.0, priceMode = "body", unit = "corpo")))
        BathroomTemplate.apply(r, base, 6500.0, mapOf("IMPERM" to 350.0, "TRASPORTO" to 200.0))
        assertEquals(4, r.items.size)
        assertEquals(BathroomTemplate.MAIN_CODE, r.items.first().priceListCode)
        assertTrue(r.items.filter { it.priceListCode.startsWith(BathroomTemplate.OPTIONAL_PREFIX) }.all { it.optional })
        assertEquals(6600.0, recalculateEstimate(r).finalTotal, 0.0)
    }

    @Test fun reopeningKeepsChoicesAndIdsAndReplacesOldOptionals() {
        val r = EstimateRecord()
        val o = base.copy(wetArea = BathroomTemplate.WetArea.SHOWER, plumbing = true)
        BathroomTemplate.apply(r, o, 5000.0, mapOf("CONTROSOFFITTO" to 400.0))
        val mainId = r.items.first().ge360Id
        assertEquals(o, BathroomTemplate.decode(r.items.first().internalNote))
        BathroomTemplate.apply(r, o.copy(plumbing = false), 5200.0, mapOf("MURETTI" to 300.0))
        assertEquals(mainId, r.items.first().ge360Id)
        assertEquals(listOf(BathroomTemplate.MAIN_CODE, "BAGNO-OPZ-MURETTI"), r.items.map { it.priceListCode })
        assertFalse(BathroomTemplate.decode(r.items.first().internalNote)!!.plumbing)
    }
}
