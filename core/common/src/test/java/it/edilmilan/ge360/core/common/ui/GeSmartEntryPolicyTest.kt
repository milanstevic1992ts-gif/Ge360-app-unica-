package it.edilmilan.ge360.core.common.ui

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class GeSmartEntryPolicyTest {
    @Test fun searchKeepsOriginalIndicesAndExplicitClear() {
        val labels = listOf("Nessuno", "Mario Rossi · via Roma", "Mario Rossi · via Giulia", "José Bianchi")
        assertEquals(listOf(0, 2), GeSmartEntryPolicy.matchingIndices("GIULIA rossi", labels, 1))
        assertEquals(listOf(3), GeSmartEntryPolicy.matchingIndices("jose", labels))
        assertEquals(listOf(1, 2), GeSmartEntryPolicy.matchingIndices("Mario Rossi", labels))
        assertEquals(listOf(0), GeSmartEntryPolicy.matchingIndices("zzz", labels, 1))
        assertEquals(labels.indices.toList(), GeSmartEntryPolicy.matchingIndices(" ", labels))
    }
    @Test fun addressSuggestionDoesNotOverwriteManualInput() {
        assertEquals("Via Roma", GeSmartEntryPolicy.suggestedAddress("", " Via Roma "))
        assertNull(GeSmartEntryPolicy.suggestedAddress("Via Giulia", "Via Roma"))
        assertNull(GeSmartEntryPolicy.suggestedAddress("", null))
        assertNull(GeSmartEntryPolicy.suggestedAddress("", " "))
    }
    @Test fun quickDateUsesLocalCalendarAcrossDstAndKeepsTime() {
        val zone = ZoneId.of("Europe/Rome")
        val now = ZonedDateTime.of(2026, 3, 28, 12, 0, 0, 0, zone)
        val expected = ZonedDateTime.of(2026, 3, 29, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expected, GeSmartEntryPolicy.quickDueAt(now.toInstant().toEpochMilli(), 0, 1, zone))
        val existing = now.withHour(15).withMinute(30)
        assertEquals(existing.plusDays(1).toInstant().toEpochMilli(),
            GeSmartEntryPolicy.quickDueAt(now.toInstant().toEpochMilli(), existing.toInstant().toEpochMilli(), 1, zone))
    }
    @Test fun pulseRejectsInvalidValuesInsteadOfReplacingThem() {
        assertEquals(50, GeSmartEntryPolicy.validPulse(" 50 "))
        assertEquals(0, GeSmartEntryPolicy.validPulse("0"))
        assertEquals(100, GeSmartEntryPolicy.validPulse("100"))
        listOf("", "-1", "101", "abc").forEach { assertNull(GeSmartEntryPolicy.validPulse(it)) }
    }
}
