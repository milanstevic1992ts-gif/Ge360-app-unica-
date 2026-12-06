package it.edilmilan.ge360.attrezzi

import org.junit.Assert.*
import org.junit.Test

class InventoryLinkedReturnTest {
    private val consumed=MaterialStockMovement(ge360Id="original",materialGe360Id="material",
        type=MaterialStockMovement.TYPE_CONSUME,quantity=-5.0,unit="kg",jobsiteId="job")
    private val returned=consumed.copy(ge360Id="return",type=MaterialStockMovement.TYPE_RETURN,
        quantity=5.0,reversesId="original")
    @Test fun linkedReturnCancelsNetConsumptionOnly() {
        val result=MaterialVarianceRulesV1.compare("material","kg",null,listOf(consumed,returned),"job",true)
        assertEquals(0.0,result.observedConsumption,0.0)
        assertEquals(5.0,result.observedReturnsToStock,0.0)
        assertEquals(2,result.recordedMovements)
    }
    @Test fun unlinkedLegacyReturnDoesNotCancelConsumption() {
        val result=MaterialVarianceRulesV1.compare("material","kg",null,listOf(consumed,returned.copy(reversesId="")),"job",true)
        assertEquals(5.0,result.observedConsumption,0.0)
    }
    @Test fun missingOriginalPreventsPreciseVariance() {
        val result=MaterialVarianceRulesV1.compare("material","kg",null,listOf(returned),"job",true)
        assertEquals(MaterialComparisonStatusV1.PARTIAL_HISTORY,result.status)
    }
}
