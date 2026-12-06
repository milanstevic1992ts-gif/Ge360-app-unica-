package it.edilmilan.ge360.jarvis

import org.json.JSONObject
import java.time.LocalDate

/** Validate the existing backend envelope, never interpret model prose as evidence. */
object JarvisProtocol {
    data class Memory(val id: String,val session: String,val content: String)
    data class Reminder(val title: String,val due: LocalDate?,val jobHint: String,val source: String)
    data class Analysis(val reply: String,val status: String,val intent: String,
                        val memory: Memory?=null,val reminder: Reminder?=null,val executed: Boolean=false)
    private fun str(row:JSONObject,key:String,max:Int,blank:Boolean=false):String {
        val v=row.get(key)
        require(v is String && v.length<=max && (blank || v.isNotBlank())) { "Risposta Jarvis non valida" }
        return v
    }
    private fun bool(row:JSONObject,key:String):Boolean {
        val v=row.get(key)
        require(v is Boolean) { "Risposta Jarvis non valida" }
        return v
    }
    fun parse(root:JSONObject,session:String,request:String,dryRun:Boolean,expected:Memory?=null):Analysis {
        require(JarvisReliabilityPolicy.validId(session))
        val reply=str(root,"reply",32000)
        val intent=str(root,"intent",128)
        val status=str(root,"actionStatus",32)
        val approval=bool(root,"needsApproval")
        require(JarvisReliabilityPolicy.validStatus(status,dryRun)) { "Stato incompatibile con la richiesta" }
        if(root.has("confidence")) {
            val v=root.get("confidence")
            require(v is Number && v.toDouble().isFinite() && v.toDouble() in 0.0..1.0)
        }
        if(!dryRun) {
            require(expected!=null && expected.session==session)
            if(status=="blocked") return Analysis(reply,status,intent)
            require(intent=="ge360.memory" && !approval)
            val p=root.getJSONObject("proposal")
            val m=p.getJSONObject("executionResult").getJSONObject("memory")
            require(JarvisReliabilityPolicy.memoryReceipt(expected.id,session,expected.content,
                str(p,"id",128),str(p,"sessionId",128),str(p,"status",32),str(p,"toolName",128),
                str(p.getJSONObject("arguments"),"content",12000),str(m,"id",128),str(m,"sourceRef",128),
                str(m,"content",12000))) { "Ricevuta memoria divergente" }
            return Analysis(reply,status,intent,executed=true)
        }
        val a=root.optJSONObject("proposedAction")
        if(root.has("proposedAction")) require(a!=null)
        if(status=="read_only") require(!approval && a==null && !root.has("proposal"))
        if(status=="proposed" && intent=="ge360.memory") {
            require(approval && a!=null && str(a,"type",128)=="ge360.memory.remember" && bool(a,"executionAvailable"))
            val p=root.getJSONObject("proposal")
            val id=str(a,"proposalId",128)
            val content=str(a,"content",12000)
            require(JarvisReliabilityPolicy.validId(id) && str(p,"id",128)==id && str(p,"sessionId",128)==session &&
                str(p,"status",32)=="proposed" && str(p,"toolName",128)=="ge360_remember" &&
                str(p.getJSONObject("arguments"),"content",12000)==content)
            return Analysis(reply,status,intent,memory=Memory(id,session,content))
        }
        if(status=="client_action") {
            require(intent=="ge360.reminder" && a!=null && !approval && str(a,"type",128)=="ge360.reminder.create" &&
                str(a,"executionMode",32)=="client" && bool(a,"executionAvailable") && str(a,"sessionId",128)==session)
            val source=str(a,"sourceText",12000)
            require(source==request)
            val due=str(a,"dueDate",10,true).takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) }
            require(str(a,"persistence",32)==(if(due==null) "until_done" else "scheduled"))
            return Analysis(reply,status,intent,reminder=Reminder(str(a,"title",300),due,str(a,"jobsiteHint",160,true),source))
        }
        return Analysis(reply,status,intent)
    }
}
