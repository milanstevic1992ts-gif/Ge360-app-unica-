package it.edilmilan.ge360.jarvis

import it.edilmilan.ge360.core.common.JarvisContextLink
import org.junit.Assert.*
import org.junit.Test

class JarvisContextRequestTest {
    @Test fun noSharingWithoutOptIn() {
        val facts = JarvisContextFacts(JarvisContextLink.Kind.ESTIMATE,total=3200.0)
        assertEquals("domanda", JarvisContextRequest.compose("domanda",facts,false))
        val shared = JarvisContextRequest.compose("domanda",facts,true)
        assertTrue(shared.contains("3200.0"))
        assertTrue(shared.endsWith("domanda"))
        assertTrue(runCatching { JarvisContextRequest.compose("domanda",null,true) }.isFailure)
    }

    @Test fun contextDoesNotPermitExecution() {
        assertFalse(JarvisContextRequest.canExecute(true,false))
        assertTrue(JarvisContextRequest.canExecute(true,true))
        assertTrue(JarvisContextRequest.canExecute(false,false))
    }

    @Test fun invalidReferencesAndUntrustedStatus() {
        assertNull(JarvisContextLink.parse("SURVEY","123"))
        assertNull(JarvisContextLink.parse("UNKNOWN","a8ed6d93-5fd6-42bb-8e72-2c17fac44fe6"))
        assertNotNull(JarvisContextLink.parse("JOBSITE","a8ed6d93-5fd6-42bb-8e72-2c17fac44fe6"))
        val facts = JarvisContextFacts(JarvisContextLink.Kind.ESTIMATE,status="untrusted secret",total=Double.NaN)
        assertFalse(facts.text().contains("untrusted secret"))
        assertFalse(facts.text().contains("NaN"))
    }
}
