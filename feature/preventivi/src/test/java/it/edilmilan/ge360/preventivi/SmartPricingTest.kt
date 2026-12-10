package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class SmartPricingTest {
    private fun item(code: String = "PAV-SPC-001", unit: String = "m²", description: String = "Solo posa") =
        EstimateItem(priceListCode = code, name = "Posa SPC", unit = unit, description = description, unitPrice = 21.0)
    private fun sample(item: EstimateItem, at: Long = 1, status: String = EstimateStatuses.ACCEPTED) =
        SavedWorkPrice(item, status, at)

    @Test fun recentPriceRequiresExactScopeAndNeverMutatesItem() {
        val target = item()
        val newer = item().copy(unitPrice = 25.0)
        val history = SmartPricing(listOf(sample(target), sample(newer, 3, EstimateStatuses.DRAFT),
            sample(item(description = "Fornitura e posa").copy(unitPrice = 90.0), 4)))
        assertEquals(25.0, history.latest(target)!!.item.unitPrice, 0.0)
        assertEquals(EstimateStatuses.DRAFT, history.latest(target)!!.status)
        assertNull(history.latest(item(unit = "ml")))
        assertNull(history.latest(target.copy(priceMode = "body")))
        assertEquals(21.0, target.unitPrice, 0.0)
    }
    @Test fun invalidRejectedOptionalAndLinkedRowsAreExcluded() {
        val rows = listOf(sample(item().copy(unitPrice = Double.NaN)), sample(item().copy(unitPrice = 0.0)),
            sample(item().copy(optional = true)), sample(item().copy(included = false)),
            sample(item().copy(internalNote = "GE360_METRICO_V1: test")), sample(item(), status = EstimateStatuses.REJECTED),
            sample(item(code = "ROOM/r/w")), sample(item().copy(quantity = 0.0)))
        val history = SmartPricing(rows)
        assertNull(history.latest(item()))
        assertTrue(history.customWorks().isEmpty())
    }
    @Test fun customWorksUseStableIdentityAndLatestSavedPrice() {
        val free = item(code = "")
        val one = SmartPricing(listOf(sample(free))).customWorks()
        val two = SmartPricing(listOf(sample(free), sample(free.copy(unitPrice = 30.0), 2))).customWorks()
        assertEquals(one.keys, two.keys)
        assertEquals(30.0, two.values.single().item.unitPrice, 0.0)
        assertEquals("", two.values.single().item.priceListCode)
    }
    @Test fun relatedCodesAreSuggestionsOnlyAndExcludeExistingWork() {
        val rows = listOf(item(), item(code = "BAT-001"))
        assertTrue("PAV-AUT-001" in SmartPricing.relatedCodes(rows))
        assertFalse("BAT-001" in SmartPricing.relatedCodes(rows))
        assertTrue(SmartPricing.relatedCodes(listOf(item().copy(optional = true))).isEmpty())
    }
}
