package it.edilmilan.ge360.core.bridge

import java.net.URI
import java.util.Locale

/** Pure client transport policy. Server authentication is still authoritative. */
object BridgeRequestPolicy {
    private val reserved = setOf("authorization","host","cookie","proxy-authorization","connection",
        "content-length","transfer-encoding","content-type","accept","x-ge360-protocol",
        "x-ge360-api-version","x-ge360-request-id")
    private val allowedExtra = setOf("x-ge360-device-id","x-ge360-trainer-token")
    private val publicPaths = setOf("/health","/api/v1/health","/api/v1/ready","/api/v1/capabilities")
    fun endpoint(value: String): URI {
        val uri = URI(value)
        require(uri.scheme?.lowercase(Locale.ROOT) in setOf("https","http") &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawQuery == null &&
            uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535)) { "Endpoint Bridge non valido" }
        validatePath(uri.rawPath.ifEmpty { "/" })
        return uri
    }
    fun validatePath(value: String) {
        val path = value.substringBefore('?')
        require(path.startsWith("/") && !path.startsWith("//") &&
            path.matches(Regex("[A-Za-z0-9._~/-]+")) &&
            path.split('/').none { it == "." || it == ".." } &&
            !path.contains("//") && !value.contains('#') &&
            value.all { it.code in 33..126 }) { "Percorso Bridge non valido" }
    }
    fun validSecret(value: String): Boolean = value.length <= 4096 &&
        value.all { it.code in 33..126 }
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
        if (uri.scheme.equals("http",true)) {
            require(allowHttp && method == "GET" && path in publicPaths &&
                token.isBlank() && extra.isEmpty()) { "HTTP consentito solo per diagnostica pubblica senza credenziali" }
        }
    }
}
