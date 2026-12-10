package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateCartTest {
    @Test fun roomFilteringNeverMutatesCartOrAmounts() {
        val a = EstimateItem(ge360Id = "a", room = " Bagno ", total = 100.0)
        val b = EstimateItem(ge360Id = "b", room = "Cucina", total = 200.0)
        val c = EstimateItem(ge360Id = "c", total = 50.0)
        val rows = mutableListOf(a, b, c)
        assertEquals(listOf("", "Bagno", "Cucina"), EstimateCart.rooms(rows))
        assertEquals(listOf(a), EstimateCart.visible(rows, "Bagno"))
        assertEquals(listOf(c), EstimateCart.visible(rows, ""))
        assertEquals(rows, EstimateCart.visible(rows, null))
        assertEquals(350.0, rows.sumOf { it.total }, 0.0)
    }

    @Test fun duplicationCreatesIndependentIdentityAndPreservesCommercialFields() {
        val a = EstimateItem(id = 9, estimateId = 4, ge360Id = "a", priceListCode = "PAV-SPC-001",
            room = "Camera", name = "Posa SPC", quantity = 18.0, unit = "m²", unitPrice = 21.0, total = 378.0)
        val copy = EstimateCart.duplicate(a, setOf(a.priceListCode), false)!!
        assertNotEquals(a.ge360Id, copy.ge360Id)
        assertEquals(0L, copy.id); assertEquals(0L, copy.estimateId)
        assertEquals(a.copy(id = 0, estimateId = 0, ge360Id = copy.ge360Id, total = 0.0), copy)
        copy.quantity = 9.0
        assertEquals(18.0, a.quantity, 0.0)
        assertNotNull(EstimateCart.duplicate(EstimateItem(ge360Id = "free"), emptySet(), false))
    }

    @Test fun linkedAndUnknownRowsCannotBeDuplicatedOrReassigned() {
        val codes = listOf("ROOM/r/w", "ROOM-MANUAL/r/w", "CAP-09", "BAGNO-01", "OLD-UNKNOWN")
        codes.forEach { code ->
            assertNull(EstimateCart.duplicate(EstimateItem(priceListCode = code), emptySet(), false))
        }
        assertNull(EstimateCart.duplicate(EstimateItem(internalNote = "GE360_METRICO_V1: source"), emptySet(), false))
        assertNull(EstimateCart.duplicate(EstimateItem(internalNote = "[GE360_ROOM_META]{}"), emptySet(), false))
        assertNull(EstimateCart.duplicate(EstimateItem(), emptySet(), true))
        assertNull(EstimateCart.duplicate(EstimateItem(description = "[METRATURA COPIATA DA RIVERIFICARE]"), emptySet(), false))
        assertFalse(EstimateCart.canOrganize(EstimateItem(priceListCode = "CAP-09"), setOf("CAP-09"), false))
        assertTrue(EstimateCart.isStandaloneTechnical(EstimateItem(priceListCode = "CAP-09")))
    }

    @Test fun moveUsesIdentityEvenWhenFilteredAndRejectsBoundaries() {
        val a = EstimateItem(ge360Id = "a")
        val b = EstimateItem(ge360Id = "b", room = "Bagno")
        val c = EstimateItem(ge360Id = "c", room = "Bagno")
        val rows = mutableListOf(a,b,c)
        assertTrue(EstimateCart.move(rows, "c", -1))
        assertEquals(listOf(a,c,b), rows)
        assertFalse(EstimateCart.move(rows, "a", -1))
        assertFalse(EstimateCart.move(rows, "missing", 1))
        assertFalse(EstimateCart.move(rows, "b", 1))
        assertEquals(listOf(a,c,b), rows)
    }
}
