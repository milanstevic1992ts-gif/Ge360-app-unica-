package it.edilmilan.ge360.jarvis

import android.content.Context
import it.edilmilan.ge360.core.common.JarvisContextLink
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.planimetrie.FloorPlanStore
import it.edilmilan.ge360.planimetrie.PlanGeometryQuantitiesV2
import it.edilmilan.ge360.planimetrie.PlanWorkBindingV1

internal object JarvisContextReader {
    /** Read the exact saved record by UUID; no fallback to another record. */
    fun read(context: Context, ref: JarvisContextLink.Ref): JarvisContextFacts = when (ref.kind) {
        JarvisContextLink.Kind.JOBSITE -> JobsiteStore(context).use { jobs ->
            val record = jobs.getByGe360Id(ref.uuid) ?: error("Cantiere non disponibile")
            val progress = jobs.progressSummary(record.ge360Id)?.percent
            val finance = FinanceStore(context).use { it.jobsiteSummary(record.ge360Id) }
            JarvisContextFacts(ref.kind, status=record.status, progress=progress,
                income=finance.income, expense=finance.expense)
        }
        JarvisContextLink.Kind.ESTIMATE -> EstimateStore(context).use { store ->
            val record = store.getByGe360Id(ref.uuid) ?: error("Preventivo non disponibile")
            JarvisContextFacts(ref.kind, status=record.status, count=record.items.size,
                included=record.items.count { it.included && !it.optional },
                protected=store.isProtected(record), total=record.finalTotal)
        }
        JarvisContextLink.Kind.SURVEY -> FloorPlanStore(context).use { store ->
            val plan = store.get(ref.uuid) ?: error("Rilievo non disponibile")
            val rooms = store.rooms(plan.ge360Id)
            val walls = rooms.associate { it.ge360Id to store.walls(it.ge360Id) }
            fun total(surface: String): Double? {
                if (rooms.isEmpty()) return null
                val values = rooms.map { room ->
                    runCatching { PlanGeometryQuantitiesV2.measure(room, walls[room.ge360Id].orEmpty(), surface).quantityM2 }
                        .getOrNull()
                }
                if (values.any { it == null }) return null
                return values.filterNotNull().sum().takeIf { it.isFinite() }
            }
            JarvisContextFacts(ref.kind, count=rooms.size, floor=total(PlanWorkBindingV1.FLOOR),
                ceiling=total(PlanWorkBindingV1.CEILING), walls=total(PlanWorkBindingV1.WALLS))
        }
    }
}
