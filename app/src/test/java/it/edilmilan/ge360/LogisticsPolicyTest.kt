package it.edilmilan.ge360

import it.edilmilan.ge360.attrezzi.MaterialStockItem
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LogisticsPolicyTest {
    private val today=LocalDate.of(2026,12,11)
    private fun stock(name:String="Colla",unit:String="kg",supplier:String="Fornitore A") =
        MaterialStockItem(name=name,unit=unit,supplier=supplier)
    @Test fun exactUniqueSupplierOnly() {
        assertEquals("Fornitore A",LogisticsPolicy.supplier(" colla ","KG",listOf(stock())))
        assertNull(LogisticsPolicy.supplier("Colla","pz",listOf(stock())))
        assertNull(LogisticsPolicy.supplier("Colla","kg",listOf(stock(),stock(supplier="B"))))
        assertNull(LogisticsPolicy.supplier("Colla","kg",listOf(stock().copy(active=false))))
    }
    @Test fun todayTomorrowAndUnscheduledNeverLoseOverdue() {
        fun row(id:String,date:LocalDate?)=LogisticsRow(id,"site",LogisticsSection.ACTIONS,id,"",date)
        val rows=listOf(row("past",today.minusDays(1)),row("today",today),row("tomorrow",today.plusDays(1)),
            row("future",today.plusDays(2)),row("none",null))
        assertEquals(setOf("past","today","none"),LogisticsPolicy.visible(rows,null,0,today).map{it.key}.toSet())
        assertEquals(4,LogisticsPolicy.visible(rows,null,1,today).size)
        assertEquals(5,LogisticsPolicy.visible(rows,null,2,today).size)
    }
    @Test fun siteFilterAndEvidenceAreSeparate() {
        val evidence=LogisticsRow("ddt","a",LogisticsSection.DDT,"DDT","",today.plusDays(10),actionable=false)
        val action=LogisticsRow("task","b",LogisticsSection.ACTIONS,"Trasporto","",today)
        assertEquals(listOf(evidence),LogisticsPolicy.visible(listOf(evidence,action),"a",0,today))
    }
    @Test fun urgencyAndDateSorting() {
        val a=LogisticsRow("a","site",LogisticsSection.PURCHASES,"A","")
        val b=a.copy(key="b",title="B",urgent=true)
        assertEquals(listOf("b","a"),LogisticsPolicy.visible(listOf(a,b),null,2,today).map{it.key})
    }
    @Test fun malformedDateIsNotSilentlyUndated() {
        assertTrue(runCatching { LogisticsPolicy.date("bad") }.isFailure)
        assertNull(LogisticsPolicy.date(""))
    }
}
