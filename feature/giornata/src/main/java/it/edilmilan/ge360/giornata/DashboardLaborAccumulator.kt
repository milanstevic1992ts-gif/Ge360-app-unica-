package it.edilmilan.ge360.giornata

/** Mutable per-job accumulator used only within one read cursor.
 * The legacy dashboard did not round per session: preserve that formula. */
internal class DashboardLaborAccumulator(private val now:Long) {
    var minutes:Long=0
        private set
    var cost:Double=0.0
        private set
    fun add(startedAt:Long,endedAt:Long,hourlyRate:Double) {
        val duration=((if(endedAt>0) endedAt else now)-startedAt).coerceAtLeast(0L)/60_000L
        minutes+=duration
        cost+=(duration/60.0)*hourlyRate.coerceAtLeast(0.0)
    }
}
