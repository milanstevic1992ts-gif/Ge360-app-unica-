package it.edilmilan.ge360.giornata

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CrewPlanningPolicyTest {
    private val date=LocalDate.of(2026,12,11)
    private fun assignment(site:String="a",minutes:Int=480,status:String=PersonnelAssignment.STATUS_PLANNED) =
        PersonnelAssignment(personnelId="p",jobsiteId=site,workDate=date.toString(),plannedMinutes=minutes,status=status)
    private val request=CrewBatchRequest(listOf("p"),date,120)
    @Test fun plannedLoadExcludesCancelledAndOtherDates() {
        val rows=listOf(assignment(),assignment("b",60,PersonnelAssignment.STATUS_CANCELLED),
            assignment("c").copy(workDate=date.plusDays(1).toString()))
        assertEquals(480L,CrewPlanningPolicy.load("p",date,rows,null).plannedMinutes)
    }
    @Test fun absentCannotBeOverridden() {
        val absence=CrewAvailability("p",date,0,"Ferie",1)
        assertTrue(runCatching { CrewPlanningPolicy.checkNew(request,"a",emptyList(),listOf(absence),true) }.isFailure)
    }
    @Test fun capacityAndMultipleSitesRequireExplicitReview() {
        val rows=listOf(assignment())
        assertTrue(runCatching { CrewPlanningPolicy.checkNew(request,"b",rows,emptyList(),false) }.isFailure)
        CrewPlanningPolicy.checkNew(request,"b",rows,emptyList(),true)
    }
    @Test fun duplicateEvenCancelledCannotOverwriteOriginal() {
        assertTrue(runCatching { CrewPlanningPolicy.checkNew(request,"a",listOf(assignment(status=PersonnelAssignment.STATUS_CANCELLED)),emptyList(),true) }.isFailure)
    }
    @Test fun invalidBatchAndDayLimitRejected() {
        assertTrue(runCatching { CrewPlanningPolicy.validate(request.copy(personnelIds=listOf("p","p"))) }.isFailure)
        assertTrue(runCatching { CrewPlanningPolicy.validate(request.copy(minutes=17)) }.isFailure)
        assertTrue(runCatching { CrewPlanningPolicy.checkNew(request,"b",listOf(assignment(minutes=1400)),emptyList(),true) }.isFailure)
    }
}
