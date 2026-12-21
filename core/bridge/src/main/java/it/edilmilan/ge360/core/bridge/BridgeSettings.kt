package it.edilmilan.ge360.core.bridge

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** GATEWAY: il gateway IA di casa (OpenAI-compatibile) che smista verso Qwen locale. */
enum class BridgeService(val key: String) { MARKETING("marketing"), JARVIS("jarvis"), ULTRON("ultron"), GATEWAY("gateway") }

data class BridgeServiceConfig(
    val baseUrl: String = "",
    val token: String = "",
    val allowInsecureHttp: Boolean = false,
    val credentialUnavailable: Boolean = false
) {
    val configured: Boolean get() = baseUrl.isNotBlank()
    override fun toString(): String = "BridgeServiceConfig(configured=$configured, tokenPresent=${token.isNotBlank()})"
}

class SecureBridgeSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(service: BridgeService): BridgeServiceConfig {
        val storedUrl = prefs.getString("${service.key}_url", "").orEmpty()
        val baseUrl = if (service == BridgeService.JARVIS) {
            if (storedUrl.isBlank()) DEFAULT_GE360_SERVER_URL
            else runCatching { normalizeServerUrl(storedUrl) }.getOrDefault("")
        } else if (storedUrl.isBlank()) "" else runCatching { normalizeBaseUrl(storedUrl) }.getOrDefault("")
        val ciphertext = prefs.getString("${service.key}_token","").orEmpty()
        val decoded = runCatching {
            if (ciphertext.isNotBlank()) require(baseUrl.isNotBlank() && storedUrl.isNotBlank())
            decrypt(ciphertext,service,baseUrl)
        }
        return BridgeServiceConfig(
            baseUrl = baseUrl,
            token = decoded.getOrDefault(""),
            credentialUnavailable = decoded.isFailure,
            allowInsecureHttp = prefs.getBoolean("${service.key}_allow_http", false) &&
                baseUrl.startsWith("http://", ignoreCase = true)
        )
    }

    fun save(service: BridgeService, baseUrl: String, token: String, allowInsecureHttp: Boolean) {
        val normalized = if (service == BridgeService.JARVIS) normalizeServerUrl(baseUrl) else normalizeBaseUrl(baseUrl)
        require(BridgeRequestPolicy.validSecret(token.trim())) { "Credenziale Bridge non valida" }
        require(token.isBlank() || normalized.startsWith("https://",true)) { "Il token richiede HTTPS" }
        val old = get(service)
        require(!old.credentialUnavailable || token.isNotBlank()) {
            "Credenziale non leggibile: inserisci un nuovo token oppure rimuovi esplicitamente la configurazione"
        }
        require(old.baseUrl == normalized || old.token.isBlank() || token.trim() != old.token) {
            "Server cambiato: non riutilizzare il token precedente"
        }
        check(prefs.edit()
            .putString("${service.key}_url", normalized)
            .putString("${service.key}_token", encrypt(token.trim(),service,normalized))
            .putBoolean("${service.key}_allow_http", allowInsecureHttp && normalized.startsWith("http://", true))
            .commit()) { "Configurazione Bridge non salvata" }
    }

    fun clear(service: BridgeService) {
        check(prefs.edit()
            .remove("${service.key}_url")
            .remove("${service.key}_token")
            .remove("${service.key}_allow_http")
            .commit()) { "Configurazione Bridge non rimossa" }
    }

    fun exportPublicJson(): String = JSONObject().apply {
        put("schema", "ge360.bridge-settings.v1")
        BridgeService.entries.forEach { service ->
            val c = get(service)
            put(service.key, JSONObject()
                .put("baseUrl", c.baseUrl)
                .put("allowInsecureHttp", c.allowInsecureHttp)
                .put("tokenIncluded", false))
        }
    }.toString(2)

    fun importPublicJson(json: String) {
        val root = JSONObject(json)
        if (root.optString("schema") != "ge360.bridge-settings.v1") return
        BridgeService.entries.forEach { service ->
            val source = root.optJSONObject(service.key) ?: return@forEach
            val current = get(service)
            // Untrusted backup metadata must never redirect a stored credential.
            // Retain the live endpoint and consent when any local token exists.
            if (current.token.isNotBlank() ||
                prefs.getString("${service.key}_token", "").orEmpty().isNotBlank() ||
                service == BridgeService.JARVIS || service == BridgeService.ULTRON) return@forEach
            save(service, source.optString("baseUrl", current.baseUrl), "", false)
        }
    }

    private fun normalizeBaseUrl(value: String): String {
        val trimmed = value.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        BridgeRequestPolicy.endpoint(trimmed)
        return trimmed
    }

    private fun normalizeServerUrl(value: String): String {
        var candidate = value.trim()
        if (candidate.isBlank()) return DEFAULT_GE360_SERVER_URL
        candidate = EMBEDDED_HTTP_URL.find(candidate)?.value ?: candidate
        candidate = candidate.trim().trim('"', '\'').trimEnd('/', '.', ',', ';', ')', ']')
        if (!HAS_SCHEME.containsMatchIn(candidate)) candidate = "https://$candidate"
        return normalizeBaseUrl(candidate)
    }

    private fun aad(service: BridgeService, endpoint: String) =
        "ge360-bridge-v2|${service.key}|$endpoint".toByteArray(Charsets.UTF_8)

    private fun encrypt(value: String, service: BridgeService, endpoint: String): String {
        if (value.isBlank()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(aad(service,endpoint))
        val plain = value.toByteArray(Charsets.UTF_8)
        return try {
            "v2:" + Base64.encodeToString(cipher.iv + cipher.doFinal(plain),Base64.NO_WRAP)
        } finally { plain.fill(0) }
    }

    private fun decrypt(value: String, service: BridgeService, endpoint: String): String {
        if (value.isBlank()) return ""
        require(value.length <= 8192) { "Credenziale Bridge non leggibile" }
        return try {
            val modern = value.startsWith("v2:")
            val payload = Base64.decode(if(modern) value.removePrefix("v2:") else value, Base64.NO_WRAP)
            require(payload.size > IV_BYTES)
            val iv = payload.copyOfRange(0, IV_BYTES)
            val encrypted = payload.copyOfRange(IV_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            if (modern) cipher.updateAAD(aad(service,endpoint))
            val plain = cipher.doFinal(encrypted)
            try {
                String(plain, Charsets.UTF_8).also { require(BridgeRequestPolicy.validSecret(it)) }
            } finally { plain.fill(0) }
        } catch (_: Exception) {
            error("Credenziale Bridge non leggibile: riconfigura il servizio")
        }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_GE360_SERVER_URL = "https://ge360-server.taile742de.ts.net:8443"

        private val EMBEDDED_HTTP_URL = Regex("https?://[^\\s\\\"'<>]+", RegexOption.IGNORE_CASE)
        private val HAS_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
        private const val PREFS = "ge360_bridge_settings"
        private const val KEY_ALIAS = "ge360_bridge_token_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
    }
}
