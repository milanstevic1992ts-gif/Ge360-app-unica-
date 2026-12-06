package it.edilmilan.ge360.core.bridge

import org.junit.Assert.*
import org.junit.Test

class BridgeRequestPolicyTest {
    private fun validate(url:String="https://server.example:8443",token:String="test-token",
                         path:String="/api/v1/sync/state",method:String="GET",
                         extra:Map<String,String> = emptyMap(),http:Boolean=false) =
        BridgeRequestPolicy.validate(url,token,http,path,method,extra)
    @Test fun authenticatedHttpsCompatible() {
        validate()
        validate(path="/api/v1/integrations/firefly/transactions",method="POST",
            extra=mapOf("Idempotency-Key" to "ge360-finance-test"))
        validate(path="/api/v1/training/device/me",extra=mapOf("X-GE360-Device-Id" to "android-test",
            "X-GE360-Trainer-Token" to "trn_test"))
    }
    @Test fun privateApiRequiresToken() {
        assertTrue(runCatching { validate(token="") }.isFailure)
    }
    @Test fun cleartextOnlyLocalProbe() {
        validate(url="http://192.168.1.75",path="/health",http=true)
        assertTrue(runCatching { validate(url="http://192.168.1.75",http=true) }.isFailure)
        assertTrue(runCatching { validate(url="http://public.example",path="/health",http=true) }.isFailure)
    }
    @Test fun rejectsEndpointCredentialsQueryAndFragment() {
        listOf("https://user:pass@server.example","https://server.example?x=1","https://server.example#x",
            "https://server.example/../api").forEach { url -> assertTrue(runCatching { validate(url=url) }.isFailure) }
    }
    @Test fun rejectsEncodedTraversalAndControlCharacters() {
        listOf("/api/%2e%2e/health","//evil.example","/api/../health","/api?q=%0d%0a","/api?q=%ZZ")
            .forEach { path -> assertTrue(runCatching { validate(path=path) }.isFailure) }
    }
    @Test fun headerInjectionAndOverridesRejected() {
        assertTrue(runCatching { validate(extra=mapOf("Authorization" to "replacement")) }.isFailure)
        assertTrue(runCatching { validate(extra=mapOf("X-GE360-Device-Id" to "a\r\nb")) }.isFailure)
        assertTrue(runCatching { validate(extra=mapOf("Idempotency-Key" to "a","idempotency-key" to "b")) }.isFailure)
    }
    @Test fun secretCannotContainWhitespace() {
        assertTrue(runCatching { validate(token="one two") }.isFailure)
    }
}
