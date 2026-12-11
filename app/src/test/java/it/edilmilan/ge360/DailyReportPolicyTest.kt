package it.edilmilan.ge360
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.giornata.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DailyReportPolicyTest {
    private val date=LocalDate.of(2026,12,11)
    private fun event(id:Long,entity:String,detail:String,at:Long=100+id,type:String="TASK_STATUS",site:String="a") =
        WorkflowEvent(id=id,jobsiteId=site,entityId=entity,title=entity,eventType=type,detail=detail,createdAt=at)
    @Test fun finalStatusOfDayNotTodaysCurrentStatus() {
        val rows=listOf(event(1,"a",WorkflowStatuses.DONE),event(2,"a",WorkflowStatuses.TODO),
            event(3,"b",WorkflowStatuses.DONE),event(4,"b",WorkflowStatuses.TODO,300),
            event(5,"c",WorkflowStatuses.DONE,site="other"))
        val result=DailyReportPolicy.events("a",100,200,rows)
        assertEquals(listOf("b"),result.completed.map{it.entityId})
        assertEquals(listOf("a"),result.otherStatus.map{it.entityId})
    }
    @Test fun reschedulesArePreservedWithoutInventedReason() {
        val row=event(1,"a","2026-12-11 → 2026-12-12",type="OPERATIONS_RESCHEDULE")
        assertEquals(1,DailyReportPolicy.events("a",100,200,listOf(row)).rescheduled.size)
        assertTrue(DailyReportPolicy.rescheduleLabel(row).endsWith("motivo non registrato"))
        assertFalse(DailyReportPolicy.rescheduleLabel(row.copy(detail=row.detail+" · Materiale mancante")).contains("non registrato"))
    }
    @Test fun deletedTaskIsNotReportedAsDone() {
        val rows=listOf(event(1,"a",WorkflowStatuses.DONE),event(2,"a","removed",type="TASK_DELETE"))
        assertTrue(DailyReportPolicy.events("a",100,200,rows).completed.isEmpty())
    }
    @Test fun plannedAndClosedSessionsAreSeparate() {
        val plan=PersonnelAssignment(personnelId="p",personnelName="Mario",jobsiteId="a",workDate=date.toString(),plannedMinutes=480)
        val session=WorkSession(personnelId="p",collaborator="Mario",jobsiteId="a",workDate=date.toString(),startedAt=60000,endedAt=3660000)
        val actual=listOf(session,session.copy(endedAt=0),session.copy(jobsiteId="other"))
        val row=DailyReportPolicy.people("a",date,listOf(plan,plan.copy(status=PersonnelAssignment.STATUS_CANCELLED)),actual).single()
        assertEquals(480L,row.planned);assertEquals(60L,row.closed);assertEquals(1,row.running)
    }
    @Test fun legacyNameDoesNotMergeIntoUnverifiedUuid() {
        val plan=PersonnelAssignment(personnelId="p",personnelName="Mario",jobsiteId="a",workDate=date.toString())
        val legacy=WorkSession(collaborator="Mario",jobsiteId="a",workDate=date.toString(),startedAt=60000,endedAt=120000)
        assertEquals(2,DailyReportPolicy.people("a",date,listOf(plan),listOf(legacy)).size)
    }
}
