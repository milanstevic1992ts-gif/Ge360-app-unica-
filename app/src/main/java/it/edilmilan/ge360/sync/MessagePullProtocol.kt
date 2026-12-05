package it.edilmilan.ge360.sync

import it.edilmilan.ge360.messaggi.MessagePullSnapshot
import org.json.JSONObject

internal object MessagePullProtocol {
    data class Remote(val revision: Int, val checksum: String, val payload: JSONObject, val count: Int)
    fun parse(row: JSONObject, expected: DataHubProtocol.State): Remote {
        require(row.get("name") == "messaggi" && row.get("schema") == MessagePullSnapshot.SCHEMA)
        val revision = row.get("serverRevision")
        require(revision is Number && revision.toString() == expected.revision.toString() && expected.revision > 0)
        require(row.get("checksum") == expected.checksum)
        val payload = row.getJSONObject("payload")
        val count = MessagePullSnapshot.validate(payload).size
        require(MessagePullSnapshot.checksum(payload) == expected.checksum) { "Checksum contenuto server non valido" }
        return Remote(expected.revision, expected.checksum, payload, count)
    }
}
