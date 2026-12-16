package it.edilmilan.ge360.core.bridge

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VaultFileIdentityTest {
    private val id = "41fc3c12-6b77-4de5-b261-f9ced48811a5"
    private val sha = "a".repeat(64)
    @Test fun stablePathAndSafeIds() {
        assertEquals("/api/v1/files/sync/scanner/$id/$sha", VaultFileIdentity.path("scanner", id, "", sha))
        assertEquals("/api/v1/files/sync/galleria/$id/$sha?jobsite=$id",
            VaultFileIdentity.path("galleria", id, id, sha))
        assertThrows(IllegalArgumentException::class.java) { VaultFileIdentity.path("scanner", "../x", "", sha) }
        assertThrows(IllegalArgumentException::class.java) { VaultFileIdentity.path("clienti", id, "", sha) }
    }
    @Test fun acknowledgementMatchesOriginal() {
        val root = JSONObject().put("id", id).put("module", "scanner").put("ge360Id", id)
            .put("jobsiteId", "").put("sha256", sha).put("sizeBytes", 12).put("contentType", "application/pdf")
        assertEquals(id, VaultFileIdentity.verifyAck(root, "scanner", id, "", sha, 12, "application/pdf"))
        assertThrows(IllegalArgumentException::class.java) {
            VaultFileIdentity.verifyAck(root, "scanner", id, "", sha, 13, "application/pdf")
        }
    }
}
