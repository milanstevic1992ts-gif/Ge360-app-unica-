package it.edilmilan.ge360.jarvis

import org.junit.Assert.*
import org.junit.Test

class JarvisReliabilityPolicyTest {
    private fun receipt(id:String="proposal-1",session:String="session-1",status:String="executed",
                        tool:String="ge360_remember",args:String="regola",memory:String="memory-1",
                        ref:String="proposal-1",content:String="regola") =
        JarvisReliabilityPolicy.memoryReceipt("proposal-1","session-1","regola",id,session,status,tool,args,memory,ref,content)
    @Test fun requestBounds() {
        assertTrue(JarvisReliabilityPolicy.validText("x".repeat(12000)))
        assertFalse(JarvisReliabilityPolicy.validText("x".repeat(12001)))
        assertFalse(JarvisReliabilityPolicy.validText(" "))
        assertFalse(JarvisReliabilityPolicy.validText("a\u0000b"))
    }
    @Test fun idBounds() {
        assertTrue(JarvisReliabilityPolicy.validId("abc-123"))
        assertFalse(JarvisReliabilityPolicy.validId("../x"))
        assertFalse(JarvisReliabilityPolicy.validId("a"))
        assertFalse(JarvisReliabilityPolicy.validId("x".repeat(129)))
    }
    @Test fun analysisCannotExecute() {
        assertTrue(JarvisReliabilityPolicy.validStatus("read_only",true))
        assertTrue(JarvisReliabilityPolicy.validStatus("client_action",true))
        assertFalse(JarvisReliabilityPolicy.validStatus("executed",true))
    }
    @Test fun executionResponseStates() {
        assertTrue(JarvisReliabilityPolicy.validStatus("executed",false))
        assertTrue(JarvisReliabilityPolicy.validStatus("blocked",false))
        assertFalse(JarvisReliabilityPolicy.validStatus("proposed",false))
        assertFalse(JarvisReliabilityPolicy.validStatus("success",false))
    }
    @Test fun receiptMatches() { assertTrue(receipt()) }
    @Test fun wrongProposal() { assertFalse(receipt(id="proposal-2")) }
    @Test fun wrongSession() { assertFalse(receipt(session="session-2")) }
    @Test fun wrongStatusOrTool() { assertFalse(receipt(status="proposed")); assertFalse(receipt(tool="delete")) }
    @Test fun wrongArguments() { assertFalse(receipt(args="altra")) }
    @Test fun wrongMemoryIdentity() { assertFalse(receipt(memory="")); assertFalse(receipt(ref="proposal-2")) }
    @Test fun wrongSavedContent() { assertFalse(receipt(content="altra")) }
}
