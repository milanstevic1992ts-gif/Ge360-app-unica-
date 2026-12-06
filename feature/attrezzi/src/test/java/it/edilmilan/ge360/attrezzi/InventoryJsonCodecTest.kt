package it.edilmilan.ge360.attrezzi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InventoryJsonCodecTest {
    @Test fun movementPreservesStoredValuationAndLinks() {
        val row=MaterialStockMovement(ge360Id="m",materialGe360Id="mat",quantity=-2.5,
            type=MaterialStockMovement.TYPE_CONSUME,unitCost=2.345,createdAt=10,valueCents=586,requestId="request")
        assertEquals(row,InventoryJsonCodec.movementFromJson(JSONObject(InventoryJsonCodec.movementToJson(row).toString())))
    }
    @Test fun oldMovementRetainsUnknownValuation() {
        val row=InventoryJsonCodec.movementFromJson(JSONObject("""{"ge360Id":"old","quantity":2,"unitCost":5}"""))
        assertEquals(-1L,row.valueCents)
        assertEquals("",row.requestId)
        assertEquals("",row.reversesId)
    }
    @Test fun reconciliationVoidSurvivesRoundTrip() {
        val link=InventoryExpenseReconciliation.Link("l","m",
            InventoryExpenseReconciliation.Expense("e","j",1000,"2026-12-01"),500,1,"Motivo verificato",2,"Annullamento motivato")
        assertEquals(link,InventoryJsonCodec.linkFromJson(JSONObject(InventoryJsonCodec.linkJson(link).toString())))
    }
}
