package it.edilmilan.ge360.backup

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class OperationsRestorePolicyTest {
    private fun task(id:String,site:String="site")=JSONObject().put("ge360Id",id).put("jobsiteId",site).put("templateId","operations-template:m")
    private fun plan(id:String,dep:String)=JSONObject().put("taskGe360Id",id).put("jobsiteId","site").put("plannedWorkdays",1)
        .put("predecessorIds",JSONArray(listOf(dep)))
    private fun workflow(tasks:List<JSONObject>,plans:List<JSONObject>)=JSONObject().put("tasks",JSONArray(tasks)).put("taskPlans",JSONArray(plans)).toString()
    @Test fun cycleAndCrossSiteRejected(){
        val cycle=workflow(listOf(task("a"),task("b")),listOf(plan("a","b"),plan("b","a")))
        assertTrue(runCatching{OperationsRestorePolicy.check(null,cycle,null,null,true)}.isFailure)
        val cross=workflow(listOf(task("a"),task("b","other")),listOf(plan("a","b")))
        assertTrue(runCatching{OperationsRestorePolicy.check(null,cross,null,null,true)}.isFailure)
    }
    @Test fun mergeCanUseRetainedPredecessor(){
        val old=workflow(listOf(task("a")),emptyList())
        val next=workflow(listOf(task("b")),listOf(plan("b","a")))
        OperationsRestorePolicy.check(old,next,null,null,false)
        assertTrue(runCatching{OperationsRestorePolicy.check(old,next,null,null,true)}.isFailure)
    }
    @Test fun legacyReplaceCannotDiscardPlans(){
        val old=workflow(listOf(task("a"),task("b")),listOf(plan("b","a")))
        val next=JSONObject().put("tasks",JSONArray(listOf(task("a"),task("b")))).toString()
        assertTrue(runCatching{OperationsRestorePolicy.check(old,next,null,null,true)}.isFailure)
    }
    @Test fun missingCrewMemberAndDuplicateAvailabilityRejected(){
        val crew=JSONObject().put("uuid","crew").put("memberIds",JSONArray(listOf("missing")))
        val root=JSONObject().put("personnel",JSONArray()).put("crewPresets",JSONArray(listOf(crew)))
        assertTrue(runCatching{OperationsRestorePolicy.check(null,null,null,root.toString(),true)}.isFailure)
        val person=JSONObject().put("ge360Id","p")
        val row=JSONObject().put("personnelId","p").put("date","2026-12-11").put("capacityMinutes",480)
        val daily=JSONObject().put("personnel",JSONArray(listOf(person))).put("crewAvailability",JSONArray(listOf(row,row)))
        assertTrue(runCatching{OperationsRestorePolicy.check(null,null,null,daily.toString(),true)}.isFailure)
    }
    @Test fun legacyOmittedDatesCannotOverwriteSameTask(){
        val old=workflow(listOf(task("a").put("operationsDate","")),emptyList())
        val next=workflow(listOf(task("a")),emptyList())
        assertTrue(runCatching{OperationsRestorePolicy.check(old,next,null,null,true)}.isFailure)
        OperationsRestorePolicy.check(old,next,null,null,false)
    }
    @Test fun legacyReplaceCannotDiscardMaterialAmounts() {
        val id="c3029691-961e-4e8e-9ac9-f027201c7e15"
        val details=it.edilmilan.ge360.centrocantiere.QuickTaskDetails(materialIds=listOf(id),
            materialAmounts=mapOf(id to it.edilmilan.ge360.centrocantiere.PlannedMaterialAmount("2.50","kg")))
        val old=workflow(listOf(task("a").put("operationsDetails",details.encode())),emptyList())
        val legacy=JSONObject(details.encode()).apply { remove("materialAmounts") }
        val next=workflow(listOf(task("a").put("operationsDetails",legacy.toString())),emptyList())
        assertTrue(runCatching { OperationsRestorePolicy.check(old,next,null,null,true) }.isFailure)
        OperationsRestorePolicy.check(old,next,null,null,false)
        OperationsRestorePolicy.check(old,old,null,null,true)
    }
}
