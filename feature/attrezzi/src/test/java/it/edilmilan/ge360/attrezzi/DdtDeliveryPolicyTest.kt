package it.edilmilan.ge360.attrezzi
import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test
class DdtDeliveryPolicyTest {
    @Test fun identityDetectsRescanAndEditedSameDocument() {
        val a = DdtDeliveryPolicy.Identity("550e8400-e29b-41d4-a716-446655440000","Fornitore A","123/26","2026-12-10")
        val b = a.copy(documentId="550e8400-e29b-41d4-a716-446655440001", supplier=" fornitore  a ")
        assertEquals(a.key(), b.key())
        assertTrue(DdtDeliveryPolicy.matchesMarker(a.marker()+" · testo",b))
        assertTrue(DdtDeliveryPolicy.matchesMarker(a.marker(),a.copy(number="124")))
        assertFalse(DdtDeliveryPolicy.matchesMarker(a.marker(),b.copy(number="124")))
    }
    @Test fun compatibleUnitsAndExactAggregation() {
        assertTrue(DdtDeliveryPolicy.sameUnit("MQ","m²"))
        assertFalse(DdtDeliveryPolicy.sameUnit("sacchi","kg"))
        val a = DdtDeliveryPolicy.Line("a","pz", BigDecimal("0.1"))
        val b = a.copy(quantity=BigDecimal("0.2"))
        assertEquals(BigDecimal("0.3"), DdtDeliveryPolicy.grouped(listOf(a,b)).single().quantity)
        assertTrue(runCatching { DdtDeliveryPolicy.grouped(listOf(a,b.copy(unit="kg"))) }.isFailure)
    }
}
