package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateUxAuditTest {
    @Test fun derivedTotalsDoNotMakeACartDirty() {
        val original = EstimateRecord(items = mutableListOf(EstimateItem(ge360Id = "a", quantity = 2.0, unitPrice = 40.0, total = 79.99)), finalTotal = 79.99)
        val recalculated = original.copy(items = mutableListOf(original.items.single().copy(total = 80.0)), finalTotal = 80.0)
        assertFalse(EstimateUxAudit.hasCartEdits(original, recalculated))
        assertTrue(EstimateUxAudit.hasCartEdits(original, recalculated.copy(items = mutableListOf(recalculated.items.single().copy(quantity = 3.0)))))
        assertTrue(EstimateUxAudit.hasCartEdits(original, recalculated.copy(discountType = "fixed", discountValue = 10.0)))
        assertTrue(EstimateUxAudit.hasCartEdits(original, recalculated.copy(items = mutableListOf())))
    }
    @Test fun orderAndInclusionAreCommercialChanges() {
        val one = EstimateItem(ge360Id = "one")
        val two = EstimateItem(ge360Id = "two")
        val original = EstimateRecord(items = mutableListOf(one, two))
        assertTrue(EstimateUxAudit.hasCartEdits(original, original.copy(items = mutableListOf(two, one))))
        assertTrue(EstimateUxAudit.hasCartEdits(original, original.copy(items = mutableListOf(one.copy(included = false), two))))
    }
    @Test fun rejectsInvalidNewAmountsButPermitsExplicitZeroPrice() {
        assertFalse(EstimateUxAudit.validInput(0.0, 40.0, false))
        assertFalse(EstimateUxAudit.validInput(2.0, Double.NaN, false))
        assertFalse(EstimateUxAudit.validInput(2.0, -1.0, false))
        assertTrue(EstimateUxAudit.validInput(2.0, 0.0, false))
        assertTrue(EstimateUxAudit.validInput(1.0, 3200.0, true))
        assertFalse(EstimateUxAudit.validTotals(EstimateRecord(finalTotal = Double.POSITIVE_INFINITY)))
    }
}
