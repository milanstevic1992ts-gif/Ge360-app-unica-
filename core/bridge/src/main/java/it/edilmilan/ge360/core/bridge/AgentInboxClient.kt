package it.edilmilan.ge360.core.bridge

import org.json.JSONObject
import java.util.UUID

data class AgentInboxItem(
    val taskId: String, val agent: String, val role: String, val kind: String,
    val title: String, val summary: String, val proposedAction: String,
    val reviewStatus: String, val reviewVersion: Int, val reviewNote: String,
    val createdAt: Long, val eventType: String, val module: String,
    val recordId: String, val assetId: String?, val sourceRevision: Long?,
    val sourceStatus: String
) {
    val canApprove: Boolean get() = reviewStatus == "pending" &&
        sourceStatus in setOf("current", "historical_unverified")
}
data class AgentInboxPage(val items: List<AgentInboxItem>, val nextAfter: String?)

object AgentInboxProtocol {
    fun validId(id: String): Boolean =
        runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
    fun parse(row: JSONObject): AgentInboxItem {
        val id = row.getString("taskId")
        require(validId(id) && validId(row.getString("recordId")))
        require(row.getString("kind") in setOf("report", "proposal", "alert"))
        require(row.getString("reviewStatus") in setOf("pending", "approved", "rejected"))
        require(row.getString("sourceStatus") in setOf("current", "changed", "unavailable", "historical_unverified"))
        require(row.getInt("reviewVersion") >= 1 && row.get("executed") == false)
        val asset = if (row.isNull("assetId")) null else row.getString("assetId").also { require(validId(it)) }
        val rev = if (row.isNull("sourceRevision")) null else row.getLong("sourceRevision")
        return AgentInboxItem(id, row.getString("agent").take(48), row.getString("role").take(32),
            row.getString("kind"), row.getString("title").take(160), row.getString("summary").take(4000),
            row.getString("proposedAction").take(2000), row.getString("reviewStatus"), row.getInt("reviewVersion"),
            row.getString("reviewNote").take(500), row.getLong("createdAt"), row.getString("eventType").take(48),
            row.getString("module").take(64), row.getString("recordId"), asset, rev, row.getString("sourceStatus"))
    }
    fun path(status: String, after: String?): String {
        require(status in setOf("all", "pending", "approved", "rejected"))
        if (after != null) {
            require(after.matches(Regex("[0-9]{1,13}:[a-f0-9-]{36}")) && validId(after.substringAfter(':')))
        }
        return "/api/v1/inbox?status=$status&limit=10" + if (after == null) "" else "&after=$after"
    }
}

class AgentInboxClient(private val config: BridgeServiceConfig) {
    private val http = JsonHttpClient()
    init {
        require(config.configured && !config.credentialUnavailable && config.token.isNotBlank())
        require(config.baseUrl.startsWith("https://", true) && !config.allowInsecureHttp)
    }
    fun list(status: String, after: String? = null): AgentInboxPage {
        val root = http.request(config, AgentInboxProtocol.path(status, after)).jsonObject()
        val rows = root.getJSONArray("items")
        require(rows.length() <= 10)
        val items = (0 until rows.length()).map { AgentInboxProtocol.parse(rows.getJSONObject(it)) }
        require(items.distinctBy { it.taskId }.size == items.size)
        val next = if (root.isNull("nextAfter")) null else root.getString("nextAfter")
        AgentInboxProtocol.path(status, next) // validate server-provided cursor before storing
        return AgentInboxPage(items, next)
    }
    fun review(item: AgentInboxItem, decision: String, note: String): AgentInboxItem {
        require(item.reviewStatus == "pending" && AgentInboxProtocol.validId(item.taskId))
        require(decision == "rejected" || (decision == "approved" && item.canApprove))
        require(note.length <= 500)
        val body = JSONObject().put("decision", decision).put("expected_version", item.reviewVersion).put("note", note)
        val result = AgentInboxProtocol.parse(http.request(config, "/api/v1/inbox/${item.taskId}/review",
            "POST", body).jsonObject())
        require(result.taskId == item.taskId && result.reviewStatus == decision &&
            result.reviewVersion == item.reviewVersion + 1)
        return result
    }
}
