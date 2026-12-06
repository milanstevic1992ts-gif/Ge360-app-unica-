package it.edilmilan.ge360.core.bridge

import java.net.URI
import java.util.Locale

/** Pure client transport policy. Server authentication is still authoritative. */
object BridgeRequestPolicy {
    private val reserved = setOf("authorization","host","cookie","proxy-authorization","connection",
        "content-length","transfer-encoding","content-type","accept","x-ge360-protocol",
        "x-ge360-api-version","x-ge360-request-id")
    private val allowedExtra = setOf("x-ge360-device-id","x-ge360-trainer-token","idempotency-key")
    private val publicPaths = setOf("/health","/api/v1/health","/api/v1/ready","/api/v1/capabilities")
    fun endpoint(value: String): URI {
        require(value.length in 1..2048)
        val uri = URI(value)
        require(uri.scheme?.lowercase(Locale.ROOT) in setOf("https","http") &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawQuery == null &&
            uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535)) { "Endpoint Bridge non valido" }
        validatePath(uri.rawPath.ifEmpty { "/" })
        return uri
    }
    fun validatePath(value: String) {
        URI(value) // reject malformed percent escapes, including in query
        val path = value.substringBefore('?')
        require(path.startsWith("/") && !path.startsWith("//") &&
            path.matches(Regex("[A-Za-z0-9._~/-]+")) &&
            path.split('/').none { it == "." || it == ".." } &&
            !path.contains("//") && !value.contains('#') &&
            value.length <= 4096 && value.all { it.code in 33..126 } &&
            !value.contains('\\') && !Regex("%(?:0[0-9a-f]|1[0-9a-f]|7f)",RegexOption.IGNORE_CASE).containsMatchIn(value)) { "Percorso Bridge non valido" }
    }
    fun validSecret(value: String): Boolean = value.length <= 4096 &&
        value.all { it.code in 33..126 }
    fun publicProbe(path: String, method: String): Boolean = method == "GET" && path in publicPaths
    fun privateLiteral(host: String): Boolean {
        if (host in setOf("localhost","[::1]","::1")) return true
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { !it.matches(Regex("0|[1-9][0-9]{0,2}")) }) return false
        val n = parts.map { it.toInt() }
        if (n.any { it !in 0..255 }) return false
        return n[0] == 10 || n[0] == 127 || (n[0] == 192 && n[1] == 168) ||
            (n[0] == 172 && n[1] in 16..31) || (n[0] == 100 && n[1] in 64..127)
    }
    fun validate(baseUrl: String, token: String, allowHttp: Boolean, path: String,
                 method: String, extra: Map<String,String>) {
        val uri = endpoint(baseUrl)
        validatePath(path)
        require(method in setOf("GET","POST","PUT","PATCH","DELETE","HEAD"))
        require(validSecret(token)) { "Credenziale Bridge non valida" }
        val names = extra.keys.map { it.lowercase(Locale.ROOT) }
        require(names.distinct().size == names.size)
        extra.forEach { (name,value) ->
            val lower = name.lowercase(Locale.ROOT)
            require(lower !in reserved && lower in allowedExtra && value.isNotBlank() && validSecret(value)) {
                "Header Bridge non autorizzato"
            }
        }
        if (publicProbe(path,method)) {
            require(extra.isEmpty())
            if (uri.scheme.equals("http",true))
                require(allowHttp && privateLiteral(uri.host)) { "HTTP solo per diagnostica locale esplicita" }
        } else {
            require(uri.scheme.equals("https",true) && token.isNotBlank()) {
                "Operazione riservata: HTTPS e token obbligatori"
            }
        }
    }
}
