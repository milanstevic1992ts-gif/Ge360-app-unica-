package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class JarvisOperationsPolicyTest {
    private val today=LocalDate.of(2026,12,11)
    private fun row(id:String,date:LocalDate?,state:OperationsExecutionState=OperationsExecutionState.TODO,
                    impediment:String?=null,technical:Boolean=false)=OperationsBoardRow(
        OperationsBoardSite("site","Nome riservato"),OperationsWorkflowItem(id,"site","Titolo riservato",state,date,"Persona riservata",1L),impediment,technical)
    @Test fun overdueAndTomorrowSeparateWithoutAutomaticMove(){
        val rows=listOf(row("past",today.minusDays(1)),row("today",today),row("tomorrow",today.plusDays(1)),row("none",null),
            row("done",today,OperationsExecutionState.COMPLETED))
        val s=JarvisOperationsPolicy.summarize(today,rows,emptyList())
        assertEquals(2,s.due.size);assertEquals(1,s.tomorrow.size);assertEquals(1,s.undated.size)
        assertEquals(1,s.week[today]);assertEquals(today.minusDays(1),s.due.first().task.plannedDate)
    }
    @Test fun noReadinessCertificationWithoutExplicitEvidence(){
        assertEquals(JarvisReadiness.UNVERIFIED,JarvisOperationsPolicy.readiness(row("a",today)))
        assertEquals(JarvisReadiness.TECHNICAL,JarvisOperationsPolicy.readiness(row("b",today,technical=true)))
        assertEquals(JarvisReadiness.BLOCKED,JarvisOperationsPolicy.readiness(row("c",today,impediment="wait")))
        assertEquals(JarvisReadiness.BLOCKED,JarvisOperationsPolicy.readiness(row("d",today,OperationsExecutionState.BLOCKED)))
    }
    @Test fun serverContextContainsCountsNotPrivateFreeText(){
        val s=JarvisOperationsPolicy.summarize(today,listOf(row("a",today)),listOf("private error"))
        val text=JarvisOperationsPolicy.serverPrompt(s,null,2)
        assertFalse(text.contains("riservato"));assertFalse(text.contains("riservata"));assertFalse(text.contains("private error"))
        assertTrue(text.contains("non verificabile"));assertTrue(text.contains("sola lettura"))
    }
    @Test fun duplicateAndWrongScopeRejected(){
        val x=row("a",today)
        assertTrue(runCatching{JarvisOperationsPolicy.summarize(today,listOf(x,x),emptyList())}.isFailure)
        assertTrue(runCatching{JarvisOperationsPolicy.summarize(today,listOf(x.copy(site=OperationsBoardSite("other","Other"))),emptyList())}.isFailure)
    }
    @Test fun warningsAndMissingFactsAreNotZero(){
        val s=JarvisOperationsPolicy.summarize(today,emptyList(),listOf("Fonte non disponibile","Fonte non disponibile"))
        assertEquals(1,s.warnings.size)
        assertTrue(JarvisOperationsPolicy.serverPrompt(s,null,null).contains("Fonti parziali: sì"))
    }
}
