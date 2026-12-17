package it.edilmilan.ge360.core.bridge

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AgentInboxProtocolTest {
    private val id = "41fc3c12-6b77-4de5-b261-f9ced48811a5"
    private fun row() = JSONObject().put("taskId", id).put("recordId", id).put("agent","office")
        .put("role","administration").put("kind","proposal").put("title","Verifica")
        .put("summary","Controllare").put("proposedAction","").put("reviewStatus","pending")
        .put("reviewVersion",1).put("reviewNote","").put("createdAt",1L).put("eventType","expense.updated")
        .put("module","spese").put("assetId",JSONObject.NULL).put("sourceRevision",2L)
        .put("sourceStatus","current").put("executed",false)
    @Test fun validatesSourceAndReviewState() {
        assertTrue(AgentInboxProtocol.parse(row()).canApprove)
        assertFalse(AgentInboxProtocol.parse(row().put("sourceStatus","changed")).canApprove)
        assertFalse(AgentInboxProtocol.parse(row().put("reviewStatus","approved")).canApprove)
        assertThrows(IllegalArgumentException::class.java) {
            AgentInboxProtocol.parse(row().put("executed",true))
        }
    }
    @Test fun learningOnlyFromMatchingServerResult() {
        val rule = JSONObject().put("taskId", id).put("role", "administration")
            .put("topic", "expense").put("instruction", "Controlla sempre la data")
            .put("status", "active").put("version", 1)
        assertFalse(AgentInboxProtocol.parse(row()).learningSupported)
        val item = row().put("learningLesson", rule)
        assertEquals("active", AgentInboxProtocol.parse(item).lesson?.status)
        assertThrows(IllegalArgumentException::class.java) {
            AgentInboxProtocol.parse(item.put("learningLesson", rule.put("role", "operations")))
        }
    }
    @Test fun validatesCursorAndStatus() {
        assertEquals("/api/v1/inbox?status=pending&limit=10&after=123:$id",
            AgentInboxProtocol.path("pending","123:$id"))
        assertThrows(IllegalArgumentException::class.java) { AgentInboxProtocol.path("all","x&limit=999") }
        assertThrows(IllegalArgumentException::class.java) { AgentInboxProtocol.path("private",null) }
    }
}
