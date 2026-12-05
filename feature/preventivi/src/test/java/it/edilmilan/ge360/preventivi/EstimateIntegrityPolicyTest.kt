package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateIntegrityPolicyTest {
    @Test fun acceptedCannotChangeCommercialContent() {
        assertFalse(EstimateIntegrityPolicy.mayWrite("Accettato", "Accettato", false, false))
    }
    @Test fun acceptedCannotBecomeDraft() {
        assertFalse(EstimateIntegrityPolicy.mayWrite("Accettato", "Bozza", true, true))
    }
    @Test fun forwardStatusAllowedWithoutContentChanges() {
        assertTrue(EstimateIntegrityPolicy.mayWrite("Accettato", "Lavoro iniziato", true, true))
        assertTrue(EstimateIntegrityPolicy.mayWrite("Lavoro iniziato", "Completato", true, true))
    }
    @Test fun snapshotProtectsEvenUnexpectedStatus() {
        assertTrue(EstimateIntegrityPolicy.protected("Bozza", true))
        assertFalse(EstimateIntegrityPolicy.mayWrite("Bozza", "Bozza", true, false))
    }
    @Test fun draftsRemainEditable() {
        assertTrue(EstimateIntegrityPolicy.mayWrite("Bozza", "Bozza", false, false))
    }
    @Test fun modifiedSnapshotRejected() {
        val original = """{"total":18.25}"""
        val hash = EstimateIntegrityPolicy.sha256(original)
        assertTrue(EstimateIntegrityPolicy.verified(original, hash))
        assertFalse(EstimateIntegrityPolicy.verified("""{"total":18.26}""", hash))
    }
}
