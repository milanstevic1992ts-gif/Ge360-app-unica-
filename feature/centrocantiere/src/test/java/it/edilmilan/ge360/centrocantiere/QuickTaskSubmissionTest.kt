package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class QuickTaskSubmissionTest {
    private val date=LocalDate.of(2026,12,11)
    @Test fun minimalTaskAndExplicitNoDate() {
        val first=QuickTaskSubmission().freeze("site","Portare ruderi",date,1,OperationsCategory.WASTE,"","")
        assertNull(first.endDate)
        assertEquals(date,first.date)
        val noDate=QuickTaskSubmission().freeze("site","Comprare colla",null,1,OperationsCategory.PURCHASE,"","")
        assertNull(noDate.date); assertNull(noDate.endDate)
        assertNotEquals(first.requestUuid,noDate.requestUuid)
    }
    @Test fun retryKeepsExactOriginalPayload() {
        val s=QuickTaskSubmission()
        val a=s.freeze("site","Rasare",date,3,OperationsCategory.WORK,"Rete","Milan")
        val b=s.freeze("other","Changed",date.plusDays(1),5,OperationsCategory.GENERAL,"changed","other")
        assertSame(a,b)
        assertEquals(date.plusDays(2),a.endDate)
        val row=QuickCapturePolicy.candidate(a,"site","Bagno")
        assertEquals("Milan",row.owner)
        assertEquals("Rete",row.detail)
        assertEquals(date.plusDays(2),OperationsWorkflowPolicy.project(row).plannedEndDate)
        assertFalse(QuickCapturePolicy.sameRequest(row.copy(owner="other"),row))
    }
    @Test fun invalidDurationAndOwnerRejected() {
        assertTrue(runCatching { QuickTaskSubmission().freeze("site","Work",null,3,OperationsCategory.WORK,"","") }.isFailure)
        assertTrue(runCatching { QuickTaskSubmission().freeze("site","Work",date,367,OperationsCategory.WORK,"","") }.isFailure)
        val session=QuickTaskSubmission()
        assertTrue(runCatching { session.freeze("site","Work",date,1,OperationsCategory.WORK,"","a".repeat(121)) }.isFailure)
        val corrected=session.freeze("site","Work",date,1,OperationsCategory.WORK,"","Milan")
        assertEquals("Milan",QuickCapturePolicy.candidate(corrected,"site","Bagno").owner)
    }
    @Test fun invalidTitleDoesNotFreezeRequest() {
        val session=QuickTaskSubmission()
        assertTrue(runCatching { session.freeze("site","a".repeat(181),date,1,OperationsCategory.WORK,"","") }.isFailure)
        val valid=session.freeze("site","Rasare",date,1,OperationsCategory.WORK,"","")
        assertEquals("Rasare",valid.title)
        assertSame(valid,session.freeze("other","Changed",date,1,OperationsCategory.GENERAL,"",""))
    }
}
