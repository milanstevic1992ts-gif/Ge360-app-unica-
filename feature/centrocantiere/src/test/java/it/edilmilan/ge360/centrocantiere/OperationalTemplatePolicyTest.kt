package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.*
import org.junit.Test

class OperationalTemplatePolicyTest {
    private val model=OperationalTemplate("test","Bagno",listOf(
        OperationalTemplateStep(WorkflowTaskTemplate("Fondi","Rasare")),
        OperationalTemplateStep(WorkflowTaskTemplate("Controllo","Verificare asciugatura"),technicalCheck=true),
        OperationalTemplateStep(WorkflowTaskTemplate("Posa","Posare"),days=2)))
    private fun build(value:OperationalTemplate=model):TemplateApplication {
        var i=0
        return OperationalTemplatePolicy.materialize(value,"site","Bagno",emptyList(),0) { "id-"+(++i) }
    }
    @Test fun canonicalIdsAndSequentialPlansWithoutInventedDates() {
        val result=build()
        assertEquals(listOf("id-1","id-2","id-3"),result.tasks.map{it.ge360Id})
        assertEquals(listOf("id-2"),result.plans.last().predecessorIds)
        assertEquals(2,result.plans.last().plannedWorkdays)
        assertTrue(result.tasks.all{it.operationsDate==null})
    }
    @Test fun waitNeedsExplicitCompletionAndCannotBeSkipped() {
        val result=build()
        val wait=result.tasks[1]; val next=result.tasks[2]
        assertNotNull(OperationalTemplatePolicy.impediment(next,result.tasks,result.plans))
        assertTrue(runCatching { OperationalTemplatePolicy.requireTransition(wait,WorkflowStatuses.NOT_NEEDED,result.tasks,result.plans) }.isFailure)
        result.tasks[0].status=WorkflowStatuses.DONE
        OperationalTemplatePolicy.requireTransition(wait,WorkflowStatuses.DONE,result.tasks,result.plans)
        wait.status=WorkflowStatuses.DONE
        assertNull(OperationalTemplatePolicy.impediment(next,result.tasks,result.plans))
    }
    @Test fun missingPlanOrMissingPredecessorFailsClosed() {
        val result=build()
        assertNotNull(OperationalTemplatePolicy.impediment(result.tasks[0],result.tasks,emptyList()))
        assertNotNull(OperationalTemplatePolicy.impediment(result.tasks[1],result.tasks.drop(1),result.plans))
    }
    @Test fun duplicateExistingTitleAndModelTitlesRejectWholeApplication() {
        val result=build()
        assertTrue(runCatching { OperationalTemplatePolicy.materialize(model,"site","Bagno",result.tasks,30) }.isFailure)
        assertTrue(runCatching { OperationalTemplatePolicy.validate(model.copy(steps=listOf(model.steps.first(),model.steps.first()))) }.isFailure)
    }
    @Test fun independentStepsAndReopeningProtection() {
        val independent=build(model.copy(sequential=false))
        assertTrue(independent.plans.all{it.predecessorIds.isEmpty()})
        val result=build()
        result.tasks[0].status=WorkflowStatuses.DONE
        result.tasks[1].status=WorkflowStatuses.IN_PROGRESS
        assertTrue(runCatching { OperationalTemplatePolicy.requireTransition(result.tasks[0],WorkflowStatuses.TODO,result.tasks,result.plans) }.isFailure)
    }
    @Test fun indexedDependencyResultsMatchSingleChecksIncludingMissingPlans() {
        val result=build()
        val cases=listOf(result.plans,result.plans.drop(1),result.plans+result.plans.first())
        cases.forEach { plans ->
            val indexed=OperationalTemplatePolicy.impediments(result.tasks,plans)
            result.tasks.forEach { task -> assertEquals(OperationalTemplatePolicy.impediment(task,result.tasks,plans),indexed[task.ge360Id]) }
        }
        result.tasks.first().status=WorkflowStatuses.DONE
        assertEquals(null,OperationalTemplatePolicy.impediments(result.tasks,result.plans)[result.tasks[1].ge360Id])
    }
}
