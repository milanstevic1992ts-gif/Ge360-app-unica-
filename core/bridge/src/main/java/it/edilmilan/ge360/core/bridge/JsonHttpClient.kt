package it.edilmilan.ge360.core.bridge

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class BridgeHttpResponse(val code: Int, val text: String) {
    fun jsonObject(): JSONObject = JSONObject(text.ifBlank { "{}" })
    fun jsonArray(): JSONArray = JSONArray(text.ifBlank { "[]" })
}

/** HTTP error code only. A non-2xx response does not prove that a mutation did not occur. */
class BridgeHttpException(
    val code: Int,
    @Suppress("UNUSED_PARAMETER") bodySnippet: String
) : IOException("HTTP $code") {
    val bodySnippet: String get() = ""

    /** HTTP classification only; not a guarantee of no side effects. */
    val isClientError: Boolean get() = code in 400..499

    /** True quando il server ha ricevuto la richiesta ma e' andato in errore. */
    val isServerError: Boolean get() = code >= 500
}

class JsonHttpClient {
    fun request(
        config: BridgeServiceConfig,
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        timeoutMs: Int = 10_000,
        extraHeaders: Map<String, String> = emptyMap(),
        followRedirects: Boolean = true,
        maxResponseChars: Int = MAX_RESPONSE_CHARS
    ): BridgeHttpResponse {
        require(config.configured) { "Servizio non configurato" }
        val cleanPath = if (path.startsWith('/')) path else "/$path"
        val verb = method.uppercase(java.util.Locale.ROOT)
        val requestId = UUID.randomUUID().toString()
        try {
            BridgeRequestPolicy.validate(config.baseUrl,config.token,config.allowInsecureHttp,cleanPath,verb,extraHeaders)
        } catch (_: Exception) {
            BridgeSecurityAudit.event(requestId,"BLOCKED")
            throw IllegalArgumentException("Richiesta Bridge bloccata: verifica HTTPS, token e parametri")
        }
        require(timeoutMs in 1..120_000)
        require(maxResponseChars in 1..MAX_MODULE_CHARS)
        require(body == null || verb !in setOf("GET","HEAD"))
        val encoded = body?.toString()?.toByteArray(Charsets.UTF_8)
        require(encoded == null || encoded.size <= 32 * 1024 * 1024) { "Richiesta Bridge troppo grande" }
        val connection = (URL(config.baseUrl.trimEnd('/') + cleanPath).openConnection() as HttpURLConnection).apply {
            // Retain the old parameter for source compatibility; never follow redirects.
            instanceFollowRedirects = false
            requestMethod = verb
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("X-GE360-Protocol", "2")
            setRequestProperty("X-GE360-Api-Version", "1")
            useCaches = false
            setRequestProperty("X-GE360-Request-Id", requestId)
            if (!BridgeRequestPolicy.publicProbe(cleanPath,verb) && config.token.isNotBlank()) setRequestProperty("Authorization", "Bearer ${config.token}")
            extraHeaders.forEach { (name, value) ->
                require(HEADER_NAME.matches(name)) { "Nome header HTTP non valido" }
                require(!value.contains('\r') && !value.contains('\n')) { "Valore header HTTP non valido" }
                setRequestProperty(name, value)
            }
            doInput = true
            if (encoded != null) {
                doOutput = true
                setFixedLengthStreamingMode(encoded.size)
            }
        }
        try {
            if (encoded != null) connection.outputStream.use { it.write(encoded) }
            val code = connection.responseCode
            BridgeSecurityAudit.event(requestId,"HTTP_$code")
            if (code !in 200..299) {
                connection.errorStream?.close()
                throw BridgeHttpException(code, "")
            }
            val text = connection.inputStream?.let { readCapped(it, maxResponseChars) }.orEmpty()
            return BridgeHttpResponse(code, text)
        } catch (e: BridgeHttpException) {
            throw e
        } catch (_: Exception) {
            BridgeSecurityAudit.event(requestId,"TRANSPORT_UNCERTAIN")
            throw IOException("Comunicazione Bridge non confermata")
        } finally {
            encoded?.fill(0)
            connection.disconnect()
        }
    }

    /**
     * Invia un file in streaming, senza caricarlo in memoria.
     *
     * Stesse regole di [request]: HTTPS e token obbligatori, nessun redirect,
     * nessun corpo o indirizzo nei log.
     */
    fun upload(
        config: BridgeServiceConfig,
        path: String,
        contentType: String,
        length: Long,
        timeoutMs: Int,
        open: () -> java.io.InputStream
    ): BridgeHttpResponse {
        require(config.configured) { "Servizio non configurato" }
        require(length > 0 && timeoutMs in 1..120_000)
        require(CONTENT_TYPE.matches(contentType)) { "Tipo file non valido" }
        val requestId = UUID.randomUUID().toString()
        try {
            BridgeRequestPolicy.validate(config.baseUrl, config.token, config.allowInsecureHttp, path, "PUT", emptyMap())
        } catch (_: Exception) {
            BridgeSecurityAudit.event(requestId, "BLOCKED")
            throw IllegalArgumentException("Richiesta Bridge bloccata: verifica HTTPS, token e parametri")
        }
        val connection = URL(config.baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "PUT"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", contentType)
            connection.setRequestProperty("X-GE360-Protocol", "2")
            connection.setRequestProperty("X-GE360-Api-Version", "1")
            connection.setRequestProperty("X-GE360-Request-Id", requestId)
            connection.setRequestProperty("Authorization", "Bearer ${config.token}")
            connection.doInput = true
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(length)
            open().use { input -> connection.outputStream.use { output -> input.copyTo(output, 64 * 1024) } }
            val code = connection.responseCode
            BridgeSecurityAudit.event(requestId, "HTTP_$code")
            if (code !in 200..299) {
                connection.errorStream?.close()
                throw BridgeHttpException(code, "")
            }
            return BridgeHttpResponse(code, connection.inputStream?.let { readCapped(it, MAX_RESPONSE_CHARS) }.orEmpty())
        } catch (e: BridgeHttpException) {
            throw e
        } catch (e: java.io.FileNotFoundException) {
            throw e
        } catch (_: Exception) {
            BridgeSecurityAudit.event(requestId, "TRANSPORT_UNCERTAIN")
            throw IOException("Comunicazione Bridge non confermata")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Legge la risposta con un tetto massimo.
     *
     * Prima era `readText()` senza limiti: un server impazzito, o un endpoint
     * sbagliato che restituisce un file, poteva far finire la memoria del
     * telefono. Qui oltre il limite si interrompe con un errore chiaro.
     */
    private fun readCapped(stream: java.io.InputStream, limit: Int): String {
        val reader = stream.bufferedReader(Charsets.UTF_8)
        val builder = StringBuilder()
        val chunk = CharArray(8 * 1024)
        reader.use {
            while (true) {
                val read = it.read(chunk)
                if (read <= 0) break
                if (builder.length + read > limit) {
                    throw IOException(
                        "Risposta del server troppo grande (oltre ${limit / 1024} KB)"
                    )
                }
                builder.appendRange(chunk, 0, read)
            }
        }
        return builder.toString()
    }

    companion object {
        private val HEADER_NAME = Regex("^[A-Za-z0-9-]+$")

        /** Tetto alla risposta: generoso per JSON, lontano dai limiti di memoria. */
        private const val MAX_RESPONSE_CHARS = 2 * 1024 * 1024

        /** Un modulo intero (es. Galleria) va riletto con lo stesso tetto usato per inviarlo. */
        const val MAX_MODULE_CHARS = 32 * 1024 * 1024

        private val CONTENT_TYPE = Regex("^[a-z]+/[a-z0-9.+-]+$")

        /**
         * Quanto del corpo di errore finisce nel messaggio.
         *
         * Il messaggio viene mostrato all'utente e salvato nei record: non e' il
         * posto per riversarci la risposta completa del server.
         */
        private const val ERROR_SNIPPET_CHARS = 400
    }
}
