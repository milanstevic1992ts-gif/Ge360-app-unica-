package it.edilmilan.ge360

import it.edilmilan.ge360.attrezzi.MaterialStockItem
import it.edilmilan.ge360.centrocantiere.OperationsCategory
import java.time.LocalDate
import java.util.Locale

internal enum class LogisticsSection(val label:String) {
    ACTIONS("Azioni logistiche"), PURCHASES("Richieste e acquisti"), TOOLS("Attrezzi e materiali per cantiere"),
    TEAM("Attività logistiche già registrate"), VAN("Preparazione furgone"), FIR("FIR aperti"), DDT("DDT registrati"),
    STOCK("Scorte basse")
}
internal data class LogisticsRow(val key:String,val site:String,val section:LogisticsSection,
    val title:String,val detail:String,val date:LocalDate?=null,val supplier:String?=null,
    val urgent:Boolean=false,val sourceId:String="",val actionable:Boolean=true)
internal object LogisticsPolicy {
    val categories=setOf(OperationsCategory.PURCHASE,OperationsCategory.TRANSPORT,OperationsCategory.WASTE,
        OperationsCategory.EQUIPMENT,OperationsCategory.DOCUMENT)
    private fun normalized(s:String)=s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
    /** Exact unique match only. Supplier is a catalog suggestion, not a confirmed order. */
    fun stockMatch(name:String,unit:String,stock:List<MaterialStockItem>):MaterialStockItem? =
        stock.filter { it.active && normalized(it.name)==normalized(name) && normalized(it.unit)==normalized(unit) }
            .singleOrNull()
    fun supplier(name:String,unit:String,stock:List<MaterialStockItem>):String? =
        stockMatch(name,unit,stock)?.supplier?.trim()?.takeIf { it.isNotBlank() }
    fun date(raw:String):LocalDate?=if(raw.isBlank()) null else LocalDate.parse(raw)
    fun period(row:LogisticsRow,today:LocalDate):Int=when {
        row.date==null->3
        row.date<today->0
        row.date==today->1
        row.date==today.plusDays(1)->2
        else->4
    }
    fun visible(rows:List<LogisticsRow>,site:String?,horizon:Int,today:LocalDate):List<LogisticsRow> {
        require(horizon in 0..2)
        return rows.filter { (site==null || it.site==site) &&
            (horizon==2 || !it.actionable || it.date==null || it.date<=today.plusDays(horizon.toLong())) }
            .sortedWith(compareBy<LogisticsRow>{it.section.ordinal}.thenByDescending{it.urgent}
                .thenBy{period(it,today)}.thenBy{it.date}.thenBy{it.title}.thenBy{it.key})
    }
}
