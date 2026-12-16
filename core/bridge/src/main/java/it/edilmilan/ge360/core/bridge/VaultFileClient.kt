package it.edilmilan.ge360.core.bridge

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/** File sync uses only the configured private GE360 backend, never an AI API. */
object VaultFileIdentity {
    const val MAX_BYTES = 50L * 1024L * 1024L
    val mimeTypes = setOf("application/pdf", "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")
    fun canonicalUuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    fun path(module: String, record: String, jobsite: String, sha256: String): String {
        require(module in setOf("scanner", "galleria") && canonicalUuid(record))
        require(jobsite.isBlank() || canonicalUuid(jobsite))
        require(sha256.matches(Regex("[a-f0-9]{64}")))
        return "/api/v1/files/sync/$module/$record/$sha256" +
            if (jobsite.isBlank()) "" else "?jobsite=$jobsite"
    }

    fun digest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val bytes = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(bytes)
                if (n < 0) break
                hash.update(bytes, 0, n)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun verifyAck(root: JSONObject, module: String, record: String, jobsite: String,
                  sha256: String, size: Long, mime: String): String {
        require(root.getString("module") == module && root.getString("ge360Id") == record &&
            root.getString("jobsiteId") == jobsite && root.getString("sha256") == sha256 &&
            root.getLong("sizeBytes") == size && root.getString("contentType") == mime)
        return root.getString("id").also { require(canonicalUuid(it)) }
    }
}

class VaultFileClient(private val config: BridgeServiceConfig) {
    private val http = JsonHttpClient()
    init {
        require(config.configured && !config.credentialUnavailable && config.token.isNotBlank())
        require(config.baseUrl.startsWith("https://", true) && !config.allowInsecureHttp)
    }
    fun checkCapability() {
        val features = http.request(config, "/api/v1/capabilities").jsonObject().getJSONArray("features")
        require((0 until features.length()).any { features.getString(it) == "file-vault.sync-v1" }) {
            "Backend non aggiornato"
        }
    }

    /** Returns true if bytes were sent, false when the server already has a verified copy. */
    fun sync(module: String, record: String, jobsite: String, mime: String,
             file: File, sha256: String): Boolean {
        require(mime in VaultFileIdentity.mimeTypes && (module != "scanner" || mime == "application/pdf"))
        val size = file.length()
        require(file.isFile && size in 1..VaultFileIdentity.MAX_BYTES)
        val path = VaultFileIdentity.path(module, record, jobsite, sha256)
        val existing = try {
            http.request(config, path, timeoutMs = 30_000).jsonObject()
        } catch (e: BridgeHttpException) {
            if (e.code != 404) throw e
            null
        }
        if (existing != null) {
            VaultFileIdentity.verifyAck(existing, module, record, jobsite, sha256, size, mime)
            return false
        }
        val root = putBytes(path, mime, file, size)
        VaultFileIdentity.verifyAck(root, module, record, jobsite, sha256, size, mime)
        return true
    }

    private fun putBytes(path: String, mime: String, file: File, size: Long): JSONObject {
        BridgeRequestPolicy.validate(config.baseUrl, config.token, false, path, "PUT", emptyMap())
        val connection = (URL(config.baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            requestMethod = "PUT"
            connectTimeout = 15_000
            readTimeout = 120_000
            useCaches = false
            doOutput = true
            setFixedLengthStreamingMode(size)
            setRequestProperty("Content-Type", mime)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer " + config.token)
            setRequestProperty("X-GE360-Protocol", "2")
            setRequestProperty("X-GE360-Api-Version", "1")
            setRequestProperty("X-GE360-Request-Id", UUID.randomUUID().toString())
        }
        try {
            file.inputStream().use { input -> connection.outputStream.use { output -> input.copyTo(output, 64 * 1024) } }
            val code = connection.responseCode
            if (code !in 200..299) {
                connection.errorStream?.close()
                throw BridgeHttpException(code, "")
            }
            val out = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > 65536) throw IOException("Risposta File Vault troppo grande")
                    out.write(buffer, 0, n)
                }
            }
            return JSONObject(out.toString("UTF-8"))
        } finally {
            connection.disconnect()
        }
    }
}
