package it.edilmilan.ge360.attrezzi

import org.junit.Assert.*
import org.junit.Test

class InventoryMovementPolicyTest {
    @Test fun decimalQuantities() { assertEquals(0.3,InventoryMovementPolicy.stockAfter(0.1,0.2),0.0) }
    @Test fun insufficientStock() { assertTrue(runCatching { InventoryMovementPolicy.stockAfter(1.0,-1.01) }.isFailure) }
    @Test fun nonFiniteRejected() { assertTrue(runCatching { InventoryMovementPolicy.stockAfter(1.0,Double.NaN) }.isFailure) }
    @Test fun weightedAverage() { assertEquals(3.0,InventoryMovementPolicy.average(10.0,2.0,10.0,4.0),0.0) }
    @Test fun centsRoundedOnce() { assertEquals(101L,InventoryMovementPolicy.valueCents(1.0,1.005)) }
    @Test fun operationIdsStableAndDistinct() {
        assertEquals(InventoryMovementPolicy.requestMovementId("a"),InventoryMovementPolicy.requestMovementId("a"))
        assertNotEquals(InventoryMovementPolicy.requestMovementId("a"),InventoryMovementPolicy.requestMovementId("b"))
        assertNotEquals(InventoryMovementPolicy.requestMovementId("a"),InventoryMovementPolicy.reversalMovementId("a"))
    }
}
