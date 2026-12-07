package it.edilmilan.ge360.centrocantiere

/** The compact view never invents or changes signals; full detail remains accessible. */
internal object SmartJobsiteOverview {
    fun visibleSignals(signals: List<JobsiteControlV12.Signal>, expanded: Boolean): List<JobsiteControlV12.Signal> {
        val sorted = signals.sortedByDescending {
            when (it.level) {
                JobsiteControlV12.Level.CRITICO -> 3
                JobsiteControlV12.Level.ATTENZIONE -> 2
                JobsiteControlV12.Level.INFO -> 1
                JobsiteControlV12.Level.OK -> 0
            }
        }
        return if (expanded) sorted else sorted.filter {
            it.level == JobsiteControlV12.Level.CRITICO || it.level == JobsiteControlV12.Level.ATTENZIONE
        }.take(3)
    }
}
