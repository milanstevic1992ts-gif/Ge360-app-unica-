package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class SimpleEstimatePricingTest {
    private fun plain(text: String) = text.replace('\u00A0', ' ').replace('\u202F', ' ')

    @Test fun measuredWithPriceUsesQuantityTimesRate() {
        val item = EstimateItem(name = "Posa di piastrelle", unit = "m²")
        SimpleEstimatePricing.apply(item, SimplePriceMode.MEASURED, 24.0, "m²", 28.0)
        assertEquals("unit", item.priceMode)
        assertEquals(672.0, item.total, 0.0001)
        assertEquals(SimplePriceMode.MEASURED, SimpleEstimatePricing.modeOf(item))
        assertFalse(SimpleEstimatePricing.isToDefine(item))
        assertEquals("24 m² × 28,00 € = 672,00 €", plain(SimpleEstimatePricing.lineLabel(item)))
    }

    @Test fun measuredToDefineKeepsQuantityAndMarksPriceMissing() {
        val item = EstimateItem(name = "Impermeabilizzazione", unit = "m²", unitPrice = 40.0, internalNote = "nota mia")
        SimpleEstimatePricing.apply(item, SimplePriceMode.MEASURED_TO_DEFINE, 12.0, "m²", 40.0)
        assertEquals(12.0, item.quantity, 0.0)
        assertEquals(0.0, item.unitPrice, 0.0)
        assertEquals(0.0, item.total, 0.0)
        assertTrue(SimpleEstimatePricing.isToDefine(item))
        assertTrue(item.internalNote.contains("nota mia"))
        assertEquals("12 m² · prezzo da definire", SimpleEstimatePricing.lineLabel(item))
    }

    @Test fun lumpSumIgnoresQuantityAndClearsMarker() {
        val item = EstimateItem(name = "Demolizioni", unit = "m²")
        SimpleEstimatePricing.apply(item, SimplePriceMode.MEASURED_TO_DEFINE, 10.0, "m²", null)
        SimpleEstimatePricing.apply(item, SimplePriceMode.LUMP_SUM, null, "m²", 650.0)
        assertEquals("body", item.priceMode)
        assertEquals("corpo", item.unit)
        assertEquals(650.0, item.total, 0.0001)
        assertFalse(item.internalNote.contains(SimpleEstimatePricing.TO_DEFINE_MARKER))
        assertEquals(SimplePriceMode.LUMP_SUM, SimpleEstimatePricing.modeOf(item))
    }

    @Test fun priceSetElsewhereUnlocksTheLine() {
        val item = EstimateItem(name = "Posa", unit = "m²")
        SimpleEstimatePricing.apply(item, SimplePriceMode.MEASURED_TO_DEFINE, 10.0, "m²", null)
        item.unitPrice = 30.0 // prezzo messo dall'editor completo, il segno nelle note resta
        assertFalse(SimpleEstimatePricing.isToDefine(item))
        assertEquals(SimplePriceMode.MEASURED, SimpleEstimatePricing.modeOf(item))
    }

    @Test fun problemsAreExplainedBeforeSaving() {
        assertNotNull(SimpleEstimatePricing.problem(SimplePriceMode.MEASURED, null, 28.0))
        assertNotNull(SimpleEstimatePricing.problem(SimplePriceMode.MEASURED, 24.0, null))
        assertNotNull(SimpleEstimatePricing.problem(SimplePriceMode.MEASURED, 24.0, 0.0))
        assertNull(SimpleEstimatePricing.problem(SimplePriceMode.MEASURED_TO_DEFINE, 24.0, null))
        assertNotNull(SimpleEstimatePricing.problem(SimplePriceMode.MEASURED_TO_DEFINE, 0.0, null))
        assertNotNull(SimpleEstimatePricing.problem(SimplePriceMode.LUMP_SUM, null, null))
        assertNotNull(SimpleEstimatePricing.problem(SimplePriceMode.LUMP_SUM, null, Double.NaN))
        assertTrue(runCatching {
            SimpleEstimatePricing.apply(EstimateItem(), SimplePriceMode.MEASURED, 1.0, "m²", null)
        }.isFailure)
    }

    @Test fun statusRequiresPricesBeforeReadyOrSent() {
        val open = EstimateItem(name = "Rasatura", unit = "m²")
        SimpleEstimatePricing.apply(open, SimplePriceMode.MEASURED_TO_DEFINE, 30.0, "m²", null)
        val record = EstimateRecord(items = mutableListOf(open))
        assertTrue(SimpleEstimatePricing.mayUseStatus(record, EstimateStatuses.DRAFT))
        assertTrue(SimpleEstimatePricing.mayUseStatus(record, EstimateStatuses.REVIEW))
        assertFalse(SimpleEstimatePricing.mayUseStatus(record, EstimateStatuses.READY))
        assertFalse(SimpleEstimatePricing.mayUseStatus(record, EstimateStatuses.SENT))
        SimpleEstimatePricing.apply(open, SimplePriceMode.MEASURED, 30.0, "m²", 12.0)
        assertTrue(SimpleEstimatePricing.mayUseStatus(record, EstimateStatuses.SENT))
    }

    @Test fun parsesItalianAndDotDecimals() {
        assertEquals(24.0, SimpleEstimatePricing.parseNumber("24")!!, 0.0)
        assertEquals(24.5, SimpleEstimatePricing.parseNumber("24,5")!!, 0.0)
        assertEquals(24.5, SimpleEstimatePricing.parseNumber("24.5")!!, 0.0)
        assertEquals(1250.0, SimpleEstimatePricing.parseNumber("1.250,00 €")!!, 0.0)
        assertNull(SimpleEstimatePricing.parseNumber(""))
        assertNull(SimpleEstimatePricing.parseNumber("abc"))
        assertNull(SimpleEstimatePricing.parseNumber("-3"))
        assertEquals("24", SimpleEstimatePricing.inputText(24.0, decimals = false))
        assertEquals("24,5", SimpleEstimatePricing.inputText(24.5, decimals = false))
        assertEquals("28,00", SimpleEstimatePricing.inputText(28.0, decimals = true))
    }

    @Test fun complexLinesStayInTheFullEditor() {
        assertTrue(SimpleEstimatePricing.simpleEditable(EstimateItem(name = "Posa", unit = "m²", quantity = 3.0)))
        assertFalse(SimpleEstimatePricing.simpleEditable(EstimateItem(priceListCode = "ROOM/abc")))
        assertFalse(SimpleEstimatePricing.simpleEditable(EstimateItem(optional = true)))
        assertFalse(SimpleEstimatePricing.simpleEditable(EstimateItem(internalNote = "GE360_RILIEVO")))
        assertFalse(SimpleEstimatePricing.simpleEditable(EstimateRecord(calculationVersion = 1)))
        assertFalse(SimpleEstimatePricing.simpleEditable(EstimateRecord(surchargeType = "percent")))
    }

    @Test fun customerDocumentShowsPriceToDefineAndPdfStaysDraft() {
        val open = EstimateItem(name = "Impermeabilizzazione", unit = "m²")
        SimpleEstimatePricing.apply(open, SimplePriceMode.MEASURED_TO_DEFINE, 12.0, "m²", null)
        assertTrue(EstimateDocumentFormatter.customerItem(open).contains("12 m² — prezzo da definire"))
        assertFalse(EstimateDocumentFormatter.customerItem(open).contains(SimpleEstimatePricing.TO_DEFINE_MARKER))
        val record = EstimateRecord(number = "PREV-1", status = EstimateStatuses.READY, items = mutableListOf(open))
        val pdf = EstimatePdfPolicy.content(record, unsaved = false)
        assertTrue(pdf.draft)
        assertTrue(pdf.heading.contains("PREZZI DA DEFINIRE"))
        assertFalse(pdf.body.contains(SimpleEstimatePricing.TO_DEFINE_MARKER))
    }

    @Test fun incompleteDraftCanBeCompletedWithoutChangingIdentity() {
        for ((q, price) in listOf("" to "", "3" to "", "" to "12,50")) {
            val item = EstimateItem(name = "Posa", internalNote = "Nota")
            SimpleEstimatePricing.applyDraft(item, SimplePriceMode.MEASURED, q, "m²", price)
            assertTrue(SimpleEstimatePricing.isToDefine(item))
            assertEquals(0.0, calculateItemTotal(item), 0.0)
            assertEquals(q.toDoubleOrNull() ?: 0.0, item.quantity, 0.0)
            assertEquals(if (price.isBlank()) 0.0 else 12.5, item.unitPrice, 0.0)
            SimpleEstimatePricing.applyDraft(item, SimplePriceMode.MEASURED, "3", "m²", "12,50")
            assertEquals(37.5, item.total, 0.0)
            assertEquals("Nota", item.internalNote)
            assertFalse(SimpleEstimatePricing.isToDefine(item))
        }
    }

    @Test fun lumpDraftAcceptsBlankButNotInvalidPrices() {
        val item = EstimateItem(name = "Pulizia")
        SimpleEstimatePricing.applyDraft(item, SimplePriceMode.LUMP_SUM, "", "corpo", "")
        assertTrue(SimpleEstimatePricing.isToDefine(item))
        assertEquals(SimplePriceMode.LUMP_SUM, SimpleEstimatePricing.modeOf(item))
        for (invalid in listOf("-2", "abc", "1,2,3")) {
            assertTrue(runCatching { SimpleEstimatePricing.applyDraft(item, SimplePriceMode.LUMP_SUM, "", "corpo", invalid) }.isFailure)
        }
    }
}
