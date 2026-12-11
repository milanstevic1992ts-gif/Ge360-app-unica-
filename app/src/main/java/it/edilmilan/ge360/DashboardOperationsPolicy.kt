package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsPlanningState

internal enum class BoardFilter(val label:String) { FOCUS("Da fare"),TODAY("Oggi"),OVERDUE("Arretrate"),UNDATED("Senza data"),ATTENTION("Attenzione"),FUTURE("Programmate"),DONE("Completate oggi") }

/** UI projection only; filters never modify source rows or global KPIs. */
internal object DashboardOperationsPolicy {
    fun attention(row:OperationsBoardRow)=row.task.isOpen && (row.impediment!=null || row.technicalCheck ||
        row.task.state==OperationsExecutionState.BLOCKED || row.task.details.priority in setOf("URGENT","HIGH"))
    fun rows(board:OperationsBoardSnapshot,filter:BoardFilter,site:String?=null,person:String?=null):List<OperationsBoardRow> {
        val visible=board.groups.flatMap { it.rows }
        val candidates=when(filter) {
            BoardFilter.FOCUS -> visible
            BoardFilter.TODAY -> visible.filter { it.task.planning(board.day)==OperationsPlanningState.TODAY }
            BoardFilter.OVERDUE -> visible.filter { it.task.planning(board.day)==OperationsPlanningState.OVERDUE }
            BoardFilter.UNDATED -> visible.filter { it.task.planning(board.day)==OperationsPlanningState.UNPLANNED }
            BoardFilter.ATTENTION -> visible.filter(::attention)
            BoardFilter.FUTURE -> board.futureRows
            BoardFilter.DONE -> board.completedToday
        }
        return candidates.filter { (site==null || it.site.id==site) && (person==null || person in it.task.details.personnelIds) }
    }
    fun count(board:OperationsBoardSnapshot,filter:BoardFilter)=rows(board,filter).size
    fun groups(rows:List<OperationsBoardRow>):List<OperationsBoardGroup> =
        rows.groupBy { it.site }.map { (site,list) -> OperationsBoardGroup(site,list) }
    fun labels(row:OperationsBoardRow,names:Map<String,String>):List<String> =
        row.task.details.personnelIds.map { names[it] ?: "Dipendente non verificato" }
    fun canPostpone(row:OperationsBoardRow)=row.task.isOpen && row.task.state!=OperationsExecutionState.BLOCKED &&
        row.impediment==null && !row.technicalCheck
}
