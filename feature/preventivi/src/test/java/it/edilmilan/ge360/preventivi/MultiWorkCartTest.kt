package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiWorkCartTest {
    @Test fun totalsUseTheEstimateEngine() {
        val items = listOf(
            EstimateItem(name = "Demolizione rivestimenti", quantity = 18.4, unit = "m²", unitPrice = 18.0),
            EstimateItem(name = "Rimozione sanitari", quantity = 1.0, unit = "corpo", priceMode = "body", unitPrice = 150.0),
            EstimateItem(name = "Impermeabilizzazione doccia", quantity = 4.2, unit = "m²", unitPrice = 35.0))
        assertEquals(331.2, MultiWorkCart.lineTotal(items[0]), 0.0)
        assertEquals(628.2, MultiWorkCart.total(items), 0.0)
    }

    @Test fun measuredWorkNeedsQuantityButPriceCanWait() {
        val items = listOf(
            EstimateItem(name = "Massetto", quantity = 0.0, unit = "m²", unitPrice = 20.0),
            EstimateItem(name = "Posa", quantity = 6.0, unit = "m²", unitPrice = 0.0),
            EstimateItem(name = "Sanitari", quantity = 0.0, unit = "corpo", priceMode = "body", unitPrice = 100.0))
        assertEquals(listOf("Massetto: scrivi la quantità"), MultiWorkCart.problems(items))
        assertEquals(1, MultiWorkCart.withoutPrice(items))
    }

    @Test fun toggleKeepsTapOrder() {
        val selection = linkedMapOf<String, Int>()
        assertTrue(MultiWorkCart.toggle(selection, "b") { 2 })
        assertTrue(MultiWorkCart.toggle(selection, "a") { 1 })
        assertFalse(MultiWorkCart.toggle(selection, "b") { 2 })
        assertEquals(listOf("a"), selection.keys.toList())
    }

    @Test fun agreedPriceGoesIntoRoundingAndHitsTheExactTotal() {
        val quote = EstimateRecord(discountType = "percent", discountValue = 5.0, rounding = -3.0,
            items = mutableListOf(EstimateItem(quantity = 20.0, unit = "m²", unitPrice = 32.0),
                EstimateItem(unitPrice = 1500.0, priceMode = "body")))
        val rounding = AgreedPrice.roundingFor(quote, 2000.0)!!
        val agreed = quote.copy(items = quote.items.map { it.copy() }.toMutableList(), rounding = rounding)
        assertEquals(2000.0, recalculateEstimate(agreed).finalTotal, 0.0)
        assertNull(AgreedPrice.roundingFor(quote, -1.0))
    }
}
