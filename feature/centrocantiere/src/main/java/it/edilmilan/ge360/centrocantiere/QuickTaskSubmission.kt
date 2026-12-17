package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import java.util.UUID

/** A retry always sends the original immutable request, not changed controls. */
class QuickTaskSubmission(private val uuid:String=UUID.randomUUID().toString()) {
    private var frozen:QuickCaptureRequest?=null
    fun freeze(site:String,title:String,date:LocalDate?,days:Int,category:OperationsCategory,
               note:String,owner:String,details:QuickTaskDetails=QuickTaskDetails()):QuickCaptureRequest {
        frozen?.let { return it }
        require(days in 1..366 && (date!=null || days==1))
        val end=if(days>1) date!!.plusDays(days.toLong()-1) else null
        details.validate(date)
        val request=QuickCaptureRequest(uuid,site,title,date,category,note,end,owner,details)
        // Validate before freezing so invalid input can be corrected instead of retrying forever.
        QuickCapturePolicy.candidate(request,site,"Generale")
        return request.also { frozen=it }
    }
}
