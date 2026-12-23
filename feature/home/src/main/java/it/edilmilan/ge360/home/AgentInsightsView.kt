package it.edilmilan.ge360.home

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Dal server": i consigli delle IA locali, con risposta che torna indietro (Fatto / Non serve).
 * Si mostra subito la copia locale; lo scambio con il server gira in background.
 */
class AgentInsightsView(context: Context, private val onlyWhenNeeded: Boolean = false, private val target: (AgentInsight) -> Intent? = { null }) : LinearLayout(context) {
    private val loader = GeReadLoader<FieldSync.Status>()
    private var status: FieldSync.Status? = null

    init {
        orientation = VERTICAL
    }

    /** Ridisegna dalla copia locale e chiede al server le novità. */
    fun refresh() {
        render()
        val app = context.applicationContext
        loader.submit(work = { FieldSync.run(app) }) { outcome ->
            outcome.onSuccess { status = it; render() }
        }
    }

    fun cancel() = loader.cancel()

    private fun render() {
        removeAllViews()
        val cache = AgentInsightCache(context.applicationContext)
        val rows = AgentInsight.forToday(cache.insights(), cache.handled(), System.currentTimeMillis())
        // In Oggi una sezione vuota è solo una riga in più da saltare.
        visibility = if (onlyWhenNeeded && rows.isEmpty()) GONE else VISIBLE
        val current = status
        val subtitle = when {
            current != null && current.error.isNotBlank() -> current.error
            cache.lastSync() > 0 -> "aggiornato alle " + SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(cache.lastSync())) +
                (current?.pendingEvents?.takeIf { it > 0 }?.let { " · $it dati in coda" } ?: "")
            else -> "qui arrivano i consigli delle IA"
        }
        addView(context.geSignatureText("DAL SERVER · $subtitle", GeType.EYEBROW, true).apply {
            setPadding(0, context.dp(GeSpace.LG), 0, context.dp(GeSpace.XS))
        })
        if (rows.isEmpty()) {
            addView(context.geSignatureText("Nessun consiglio per ora.", GeType.BODY_SM))
            return
        }
        rows.forEach { insight ->
            addView(MaterialCardView(context).apply {
                radius = context.dp(14).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                setCardBackgroundColor(when (insight.priority) { 1 -> Ge360Brand.DangerSoft; 2 -> Ge360Brand.WarningSoft; else -> Ge360Brand.SurfaceWarm })
                layoutParams = LayoutParams(-1, -2).apply { bottomMargin = context.dp(GeSpace.SM) }
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    setPadding(context.dp(GeSpace.LG), context.dp(GeSpace.MD), context.dp(GeSpace.LG), context.dp(GeSpace.XS))
                    addView(TextView(context).apply {
                        text = insight.title
                        textSize = 15f
                        setTextColor(Ge360Brand.Text)
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    if (insight.detail.isNotBlank()) addView(TextView(context).apply {
                        text = insight.detail
                        textSize = GeType.BODY_SM
                        setTextColor(Ge360Brand.TextSecondary)
                    })
                    addView(LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        target(insight)?.let { screen -> addView(label("Apri") { context.startActivity(screen) }) }
                        addView(action("✓ Fatto", insight.id, InsightFeedback.DONE, cache))
                        addView(action("Non serve", insight.id, InsightFeedback.DISMISSED, cache))
                    })
                })
            })
        }
    }

    private fun action(text: String, id: String, outcome: String, cache: AgentInsightCache) = label(text) {
        cache.answer(id, outcome)
        render()
        Snackbar.make(this, if (outcome == InsightFeedback.DONE) "Segnato come fatto" else "Consiglio nascosto",
            Snackbar.LENGTH_LONG).setAction("Annulla") { cache.undo(id); render() }.show()
    }

    private fun label(value: String, onTap: () -> Unit) = TextView(context).apply {
        text = value
        textSize = 14f
        minHeight = context.dp(GeTouch.MINIMUM)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, context.dp(22), 0)
        setTextColor(Ge360Brand.PrimaryDark)
        setTypeface(typeface, Typeface.BOLD)
        setOnClickListener { onTap() }
    }
}
