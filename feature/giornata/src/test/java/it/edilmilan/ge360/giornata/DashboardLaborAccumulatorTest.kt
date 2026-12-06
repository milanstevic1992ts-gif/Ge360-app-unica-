package it.edilmilan.ge360.giornata

import org.junit.Assert.*
import org.junit.Test

class DashboardLaborAccumulatorTest {
    @Test fun matchesLegacySessionRulesAtCommonClock() {
        val now=7_200_000L
        val rows=listOf(
            WorkSession(startedAt=0,endedAt=3_600_000,hourlyRate=21.5),
            WorkSession(startedAt=3_600_000,endedAt=0,hourlyRate=25.0),
            WorkSession(startedAt=0,endedAt=59_999,hourlyRate=100.0),
            WorkSession(startedAt=8_000_000,endedAt=7_200_000,hourlyRate=100.0),
            WorkSession(startedAt=0,endedAt=60_000,hourlyRate=-3.0))
        val sum=DashboardLaborAccumulator(now)
        rows.forEach { sum.add(it.startedAt,it.endedAt,it.hourlyRate) }
        assertEquals(rows.sumOf { it.durationMinutes(now) },sum.minutes)
        assertEquals(rows.sumOf { it.laborCost(now) },sum.cost,0.0)
    }
    @Test fun emptyAccumulatorReturnsZero() {
        val sum=DashboardLaborAccumulator(0)
        assertEquals(0L,sum.minutes)
        assertEquals(0.0,sum.cost,0.0)
    }
}
