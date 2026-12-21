package it.edilmilan.ge360.home

import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.geStatRow
import it.edilmilan.ge360.core.common.ui.gePageHeader
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.scanner.InvoiceAllocationStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.spese.InvoicePaymentLink
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.time.LocalDate

/** «Conti»: grafici, margini e previsioni, separati dal lavoro di tutti i giorni. */
class ContiFragment : Fragment() {
    private lateinit var body: LinearLayout
    private val loader = GeReadLoader<Pair<List<ContiEngine.Movement>, List<ContiEngine.Site>>>()
    private var data: Pair<List<ContiEngine.Movement>, List<ContiEngine.Site>>? = null
    private var period = "6 mesi"

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        period = savedInstanceState?.getString("period") ?: period
        body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(118))
        }
        return ScrollView(context).apply {
            setBackgroundColor(Ge360Brand.Background)
            isFillViewport = true
            clipToPadding = false
            addView(body)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("period", period)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (data == null) {
            body.removeAllViews()
            body.addView(requireContext().geSignatureText("Calcolo i conti…", GeType.BODY_SM))
        }
        val app = requireContext().applicationContext
        loader.submit(work = { load(app) }) { outcome ->
            if (!isAdded) return@submit
            outcome.onSuccess { data = it; render() }
                .onFailure {
                    body.removeAllViews()
                    body.addView(requireContext().geSignatureText("Conti non disponibili: riprova tra poco.", GeType.BODY))
                }
        }
    }

    override fun onDestroyView() {
        loader.cancel()
        super.onDestroyView()
    }

    private fun load(app: Context): Pair<List<ContiEngine.Movement>, List<ContiEngine.Site>> {
        val rows = FinanceStore(app).use { it.all() }.filter { it.scope == FinanceScope.BUSINESS }
        val movements = rows.mapNotNull { r ->
            val date = runCatching { LocalDate.parse(r.date.take(10)) }.getOrNull() ?: return@mapNotNull null
            ContiEngine.Movement(date, r.type == FinanceType.INCOME, r.amount, r.category, r.jobsiteId)
        }
        val jobs = JobsiteStore(app).use { it.list() }
            .filter { it.status == JobsiteStore.STATUS_ACTIVE || it.status == JobsiteStore.STATUS_SCHEDULED }
        val accepted = setOf(EstimateStatuses.ACCEPTED, EstimateStatuses.IN_PROGRESS, EstimateStatuses.COMPLETED)
        val estimates = EstimateStore(app).use { it.dashboardHeaders() }.filter { it.status in accepted }.groupBy { it.jobsiteId }
        val labor = DailyStore(app).use { it.dashboardLabor(jobs.map { j -> j.ge360Id }.toSet(), System.currentTimeMillis()) }
        val shares = InvoiceAllocationStore(app).use { store ->
            DocumentStore(app).use { documents -> store.currentRows(documents) }
        }
        val allocations = shares.groupBy { it.jobsiteId }.mapValues { (_, parts) -> parts.sumOf { it.taxableCents } }
        val allocatedInvoices = shares.map { it.invoiceId }.toSet()
        // Cash flow still includes each payment. Site margins already include the allocated cost.
        val byJob = rows.filter { r ->
            r.type == FinanceType.INCOME || InvoicePaymentLink.refs(r.note).none { it.documentId in allocatedInvoices }
        }.groupBy { it.jobsiteId }
        val sites = jobs.mapNotNull { job ->
            val estimate = estimates[job.ge360Id]?.maxByOrNull { it.updatedAt } ?: return@mapNotNull null
            val moves = byJob[job.ge360Id].orEmpty()
            ContiEngine.Site(
                id = job.ge360Id,
                title = job.displayTitle(),
                quoted = estimate.finalTotal,
                collected = moves.filter { it.type == FinanceType.INCOME }.sumOf { it.amount },
                cost = moves.filter { it.type == FinanceType.EXPENSE }.sumOf { it.amount } + (labor[job.ge360Id]?.cost ?: 0.0) +
                    (allocations[job.ge360Id] ?: 0L) / 100.0
            )
        }
        return movements to sites
    }

    private fun render() {
        val (movements, sites) = data ?: return
        val context = requireContext()
        val months = when (period) { "3 mesi" -> 3; "Anno" -> 12; else -> 6 }
        val summary = ContiEngine.summarize(movements, sites, LocalDate.now(), months)
        body.removeAllViews()
        body.addView(context.gePageHeader("Conti e andamento", "Incassi, margini e previsioni"))
        body.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.brandRounded(Ge360Brand.Inverse, strokeDp = 0)
            val pad = context.dp(GeSpace.LG)
            setPadding(pad,pad,pad,pad)
            addView(context.geSignatureText("Incassato nel ${LocalDate.now().year}",GeType.BODY).apply {
                setTextColor(Ge360Brand.OnInverse)
            })
            addView(context.geSignatureText(ContiEngine.money(summary.collectedThisYear),GeType.DISPLAY,true)
                .apply { setTextColor(Ge360Brand.OnInverse) })
        })
        body.addView(context.geStatRow(
            card(context) {
                addView(context.geSignatureText("Da incassare",GeType.BODY_SM))
                addView(context.geSignatureText(ContiEngine.money(summary.toCollect),GeType.H2,true))
            },
            card(context) {
                addView(context.geSignatureText("Margine medio",GeType.BODY_SM))
                addView(context.geSignatureText(summary.averageMargin?.let { "$it%" } ?: "—",GeType.H2,true))
            }
        ), LinearLayout.LayoutParams(-1,-2).apply { topMargin = context.dp(GeSpace.MD) })
        body.addView(context.geFilterRow(listOf("3 mesi", "6 mesi", "Anno"), period) { period = it; render() })

        body.addView(card(context) {
            addView(context.geSignatureText("Entrate e uscite per mese", GeType.H3, true))
            addView(context.geSignatureText("Verde entrate, arancio uscite · più chiaro = previsione", GeType.CAPTION))
            addView(MonthBarsView(context).apply { this.months = summary.months })
        })

        body.addView(card(context) {
            addView(context.geSignatureText("Cassa prevista nei prossimi 90 giorni", GeType.H3, true))
            addView(context.geSignatureText("Saldo di oggi, più incassi attesi, meno la spesa media", GeType.CAPTION))
            addView(CashLineView(context).apply { points = summary.cash })
            summary.notes.forEach { addView(context.geSignatureText("• $it", GeType.BODY_SM)) }
        })

        body.addView(card(context) {
            addView(context.geSignatureText("Margine per cantiere", GeType.H3, true))
            if (sites.isEmpty()) addView(context.geSignatureText("Nessun cantiere con preventivo accettato.", GeType.BODY_SM))
            sites.sortedBy { it.marginPercent ?: 100 }.forEach { site ->
                val pct = site.marginPercent ?: 0
                val low = pct < ContiEngine.LOW_MARGIN
                addView(context.geSignatureText("${site.title} · $pct%", GeType.BODY, true).apply {
                    setTextColor(if (low) Ge360Brand.Danger else Ge360Brand.Text)
                })
                addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = pct.coerceIn(0, 100)
                    progressTintList = android.content.res.ColorStateList.valueOf(if (low) Ge360Brand.Danger else Ge360Brand.Success)
                    layoutParams = LinearLayout.LayoutParams(-1, context.dp(10))
                })
                addView(context.geSignatureText("Preventivo ${ContiEngine.money(site.quoted)} · costi ${ContiEngine.money(site.cost)} · " +
                    "da incassare ${ContiEngine.money(site.toCollect)}", GeType.CAPTION).apply {
                    setPadding(0, 0, 0, context.dp(GeSpace.SM))
                })
            }
        })

        body.addView(card(context) {
            addView(context.geSignatureText("Dove vanno le spese · $period", GeType.H3, true))
            val total = summary.categories.sumOf { it.second }.coerceAtLeast(1.0)
            if (summary.categories.isEmpty()) addView(context.geSignatureText("Nessuna spesa nel periodo.", GeType.BODY_SM))
            summary.categories.take(6).forEach { (name, value) ->
                addView(row(context, name, ContiEngine.money(value) + " · " + Math.round(value / total * 100) + "%"))
            }
        })

        body.addView(context.geSignatureText("Le previsioni usano la media degli ultimi 3 mesi e quanto resta da incassare " +
            "sui lavori accettati. Sono stime: si aggiornano ogni volta che apri questa schermata.", GeType.CAPTION).apply {
            setPadding(0, context.dp(GeSpace.MD), 0, 0)
        })
    }

    private fun row(context: Context, left: String, right: String) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, context.dp(4), 0, context.dp(4))
        addView(TextView(context).apply { text = left; textSize = GeType.BODY_SM; setTextColor(Ge360Brand.TextSecondary) },
            LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply { text = right; textSize = GeType.BODY_SM; setTextColor(Ge360Brand.Text) })
    }

    private fun card(context: Context, content: LinearLayout.() -> Unit): View = MaterialCardView(context).apply {
        applyGe360Card()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(GeSpace.MD) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(GeSpace.LG), context.dp(GeSpace.MD), context.dp(GeSpace.LG), context.dp(GeSpace.MD))
            content()
        })
    }
}
