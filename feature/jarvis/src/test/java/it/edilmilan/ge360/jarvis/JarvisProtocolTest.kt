package it.edilmilan.ge360.jarvis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class JarvisProtocolTest {
    private val session="session-1"
    private val text="ricordati regola"
    private val expected=JarvisProtocol.Memory("proposal-1",session,"regola")
    private fun envelope(status:String,intent:String,approval:Boolean)=JSONObject()
        .put("reply","Risposta").put("intent",intent).put("actionStatus",status).put("needsApproval",approval)
        .put("confidence",0.9)
    private fun proposal(status:String)=JSONObject().put("id",expected.id).put("sessionId",session)
        .put("status",status).put("toolName","ge360_remember")
        .put("arguments",JSONObject().put("content",expected.content))
    private fun proposed()=envelope("proposed","ge360.memory",true)
        .put("proposedAction",JSONObject().put("type","ge360.memory.remember").put("proposalId",expected.id)
            .put("content",expected.content).put("executionAvailable",true))
        .put("proposal",proposal("proposed"))
    private fun executed()=envelope("executed","ge360.memory",false)
        .put("proposal",proposal("executed").put("executionResult",JSONObject().put("memory",
            JSONObject().put("id","memory-1").put("sourceRef",expected.id).put("content",expected.content))))
    private fun reminder()=envelope("client_action","ge360.reminder",false)
        .put("proposedAction",JSONObject().put("type","ge360.reminder.create").put("executionMode","client")
            .put("executionAvailable",true).put("sessionId",session).put("sourceText",text)
            .put("dueDate","2026-12-07").put("persistence","scheduled").put("title","Sopralluogo").put("jobsiteHint",""))
    private fun fails(block:()->Any?)=assertTrue(runCatching(block).isFailure)
    @Test fun emptyResponseRejected() { fails { JarvisProtocol.parse(JSONObject(),session,text,true) } }
    @Test fun actualBooleanRequired() { fails { JarvisProtocol.parse(envelope("read_only","chat.general",false).put("needsApproval","false"),session,text,true) } }
    @Test fun actualConfidenceRequired() { fails { JarvisProtocol.parse(envelope("read_only","chat.general",false).put("confidence","0.9"),session,text,true) } }
    @Test fun readOnlyTextNeverAuthorizesAction() {
        val parsed=JarvisProtocol.parse(envelope("read_only","chat.general",false).put("reply","Memoria salvata"),session,text,true)
        assertFalse(parsed.executed); assertNull(parsed.memory); assertNull(parsed.reminder)
    }
    @Test fun validMemoryProposal() { assertEquals(expected,JarvisProtocol.parse(proposed(),session,text,true).memory) }
    @Test fun wrongProposalSessionRejected() { fails { JarvisProtocol.parse(proposed(),"session-2",text,true) } }
    @Test fun matchingReceiptVerified() { assertTrue(JarvisProtocol.parse(executed(),session,text,false,expected).executed) }
    @Test fun dryRunExecutedRejected() { fails { JarvisProtocol.parse(executed(),session,text,true) } }
    @Test fun missingReceiptRejected() { fails { JarvisProtocol.parse(envelope("executed","ge360.memory",false),session,text,false,expected) } }
    @Test fun blockedIsNotProofOfExecution() { assertFalse(JarvisProtocol.parse(envelope("blocked","ge360.memory",false),session,text,false,expected).executed) }
    @Test fun validReminder() { assertEquals(LocalDate.parse("2026-12-07"),JarvisProtocol.parse(reminder(),session,text,true).reminder!!.due) }
    @Test fun mismatchedReminderSourceRejected() { fails { JarvisProtocol.parse(reminder(),session,"other",true) } }
    @Test fun invalidReminderDateRejected() {
        val row=reminder(); row.getJSONObject("proposedAction").put("dueDate","2026-02-30")
        fails { JarvisProtocol.parse(row,session,text,true) }
    }
}
