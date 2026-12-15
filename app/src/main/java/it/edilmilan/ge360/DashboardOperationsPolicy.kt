package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsPlanningState

internal enum class BoardFilter(val label:String) { FOCUS("Da fare"),TODAY("Oggi"),OVERDUE("Arretrate"),UNDATED("Senza data"),ATTENTION("Attenzione"),FUTURE("Programmate"),DONE("Completate oggi"),ISSUES("In ritardo o bloccate"),IN_PROGRESS("Lavori in corso") }

/** UI projection only; filters never modify source rows or global KPIs. */
internal object DashboardOperationsPolicy {
    fun attention(row:OperationsBoardRow)=row.task.isOpen && (row.impediment!=null || row.technicalCheck ||
        row.task.state==OperationsExecutionState.BLOCKED || row.task.details.priority in setOf("URGENT","HIGH"))
    class Index(board:OperationsBoardSnapshot) {
        private val buckets=buildMap<BoardFilter,List<OperationsBoardRow>> {
            val visible=board.groups.flatMap { it.rows }
            val open = visible + board.futureRows
            put(BoardFilter.ISSUES, open.filter {
                it.task.planning(board.day) == OperationsPlanningState.OVERDUE ||
                    it.task.state == OperationsExecutionState.BLOCKED || it.impediment != null
            })
            put(BoardFilter.IN_PROGRESS, open.filter { it.task.state == OperationsExecutionState.IN_PROGRESS })
            put(BoardFilter.FOCUS,visible)
            val byDay=visible.groupBy { it.task.planning(board.day) }
            put(BoardFilter.TODAY,byDay[OperationsPlanningState.TODAY].orEmpty())
            put(BoardFilter.OVERDUE,byDay[OperationsPlanningState.OVERDUE].orEmpty())
            put(BoardFilter.UNDATED,byDay[OperationsPlanningState.UNPLANNED].orEmpty())
            put(BoardFilter.ATTENTION,visible.filter(DashboardOperationsPolicy::attention))
            put(BoardFilter.FUTURE,board.futureRows)
            put(BoardFilter.DONE,board.completedToday)
        }
        fun count(filter:BoardFilter)=buckets.getValue(filter).size
        fun rows(filter:BoardFilter,site:String?=null,person:String?=null):List<OperationsBoardRow> {
            val rows=buckets.getValue(filter)
            if(site==null && person==null)return rows
            return rows.filter { (site==null || it.site.id==site) && (person==null || person in it.task.details.personnelIds) }
        }
    }
    fun rows(board:OperationsBoardSnapshot,filter:BoardFilter,site:String?=null,person:String?=null):List<OperationsBoardRow> = Index(board).rows(filter,site,person)
    fun count(board:OperationsBoardSnapshot,filter:BoardFilter)=Index(board).count(filter)
    fun groups(rows:List<OperationsBoardRow>):List<OperationsBoardGroup> =
        rows.groupBy { it.site }.map { (site,list) -> OperationsBoardGroup(site,list) }
    fun labels(row:OperationsBoardRow,names:Map<String,String>):List<String> =
        row.task.details.personnelIds.map { names[it] ?: "Dipendente non verificato" }
    const val SITE_PAGE=5
    const val TASK_PAGE=4
    data class Page<T>(val items:List<T>,val index:Int,val pages:Int)
    fun <T> page(items:List<T>,requested:Int,size:Int):Page<T> {
        require(size>0)
        val pages=if(items.isEmpty()) 1 else (items.size-1)/size+1
        val index=requested.coerceIn(0,pages-1)
        val from=index*size
        return Page(items.subList(from,from+minOf(size,items.size-from)).toList(),index,pages)
    }
    fun canPostponeTomorrow(row:OperationsBoardRow,day:java.time.LocalDate)=canPostpone(row) &&
        (row.task.plannedDate?.let { it<=day } ?: true)
    fun canPostpone(row:OperationsBoardRow)=row.task.isOpen && row.task.state!=OperationsExecutionState.BLOCKED &&
        row.impediment==null && !row.technicalCheck
}
