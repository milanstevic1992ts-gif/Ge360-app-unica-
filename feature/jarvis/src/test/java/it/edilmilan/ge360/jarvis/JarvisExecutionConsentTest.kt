package it.edilmilan.ge360.jarvis

import org.junit.Assert.*
import org.junit.Test

class JarvisExecutionConsentTest {
    private fun proposal(c:JarvisExecutionConsent) =
        JarvisExecutionConsent.Proposal(c.invalidate(),"session","exact outgoing","https://server","fingerprint",1000,"proposal")
    @Test fun exactConsentConsumedOnce() {
        val c=JarvisExecutionConsent(); val p=proposal(c)
        assertTrue(c.offer(p))
        assertEquals(p,c.consume(p,"session","https://server","fingerprint",1001))
        assertNull(c.consume(p,"session","https://server","fingerprint",1001))
    }
    @Test fun changedEndpointRejected() {
        val c=JarvisExecutionConsent(); val p=proposal(c); c.offer(p)
        assertNull(c.consume(p,"session","https://other","fingerprint",1001))
    }
    @Test fun staleGenerationRejected() {
        val c=JarvisExecutionConsent(); val p=proposal(c); c.invalidate()
        assertFalse(c.offer(p))
    }
    @Test fun changedSessionOrCredentialRejected() {
        val c=JarvisExecutionConsent(); val p=proposal(c); c.offer(p)
        assertNull(c.consume(p,"other","https://server","fingerprint",1001))
        val next=proposal(c); c.offer(next)
        assertNull(c.consume(next,"session","https://server","different",1001))
    }
    @Test fun expiresAfterTwoMinutes() {
        val c=JarvisExecutionConsent(); val p=proposal(c); c.offer(p)
        assertNull(c.consume(p,"session","https://server","fingerprint",121001))
    }
    @Test fun onlyKnownExecutableMemoryProposalAllowed() {
        assertTrue(JarvisExecutionConsent.executable("proposed",true,true,"ge360.memory.remember","id-123"))
        assertFalse(JarvisExecutionConsent.executable("proposed",true,false,"ge360.memory.remember","id-123"))
        assertFalse(JarvisExecutionConsent.executable("proposed",true,true,"ge360.mutation","id-123"))
    }
}
