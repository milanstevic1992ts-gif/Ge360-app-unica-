package it.edilmilan.ge360.preventivi

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLinkButton
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import java.util.Locale

/**
 * La terrazza dal modello [TerraceTemplate]: si sceglie la strada (demolizione
 * o posa su posa) e cosa si fa sulle pareti, si mettono le misure e il prezzo
 * di ogni lavorazione. Ogni lavorazione e' una voce separata.
 */
object TerraceConfigurator {
    private const val DEMOLISH = "Demolizione"
    private const val OVERLAY = "Posa su posa"
    private const val WALLS_NONE = "Niente"
    private const val WALLS_NORMAL = "Rasatura"
    private const val WALLS_ARMED = "Rasatura armata"

    fun show(context: Context, estimate: EstimateRecord, onApplied: () -> Unit) {
        val existing = estimate.items.filter(TerraceTemplate::isTemplateItem)
        var options = TerraceTemplate.decode(estimate.items) ?: TerraceTemplate.Options()
        val prices = existing.associate { it.priceListCode.removePrefix(TerraceTemplate.PREFIX) to it.unitPrice }
            .filterValues { it > 0.0 }.mapValues { money(it.value) }.toMutableMap()
        // Una voce del modello che manca in un preventivo gia' fatto era stata tolta.
        val skip: MutableSet<String> = if (existing.isEmpty()) mutableSetOf() else TerraceTemplate.voices(options).map { it.key }
            .filter { key -> existing.none { it.priceListCode == TerraceTemplate.PREFIX + key } }.toMutableSet()
        fun quantityOf(m: TerraceTemplate.Measure) = existing.firstOrNull { item ->
            TerraceTemplate.voices(options).any { it.code == item.priceListCode && it.measure == m }
        }?.quantity ?: 0.0
        val numberInput = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        fun caption(text: String) = TextView(context).apply {
            this.text = text
            textSize = GeType.CAPTION
            setTextColor(Ge360Brand.TextSecondary)
        }
        fun params(top: Int = GeSpace.SM) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(top) }

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(caption("Ogni lavorazione è una voce separata, con la sua misura e il suo prezzo."))

        val voiceBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun renderVoices() {
            voiceBox.removeAllViews()
            TerraceTemplate.voices(options).forEach { v ->
                val check = CheckBox(context).apply {
                    text = v.title
                    textSize = GeType.BODY
                    isChecked = v.key !in skip
                    setOnCheckedChangeListener { _, on -> if (on) skip.remove(v.key) else skip.add(v.key) }
                }
                val price = context.geInput(hint = "€/${v.measure.unit}", inputType = numberInput, initial = prices[v.key].orEmpty())
                price.doAfterTextChanged { prices[v.key] = it?.toString().orEmpty() }
                voiceBox.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(price, LinearLayout.LayoutParams(context.dp(GeTouch.COMFORTABLE * 2), ViewGroup.LayoutParams.WRAP_CONTENT))
                }, params(GeSpace.XS))
            }
        }

        root.addView(context.geSectionLabel("Pavimento"), params(GeSpace.LG))
        root.addView(context.geFilterRow(listOf(DEMOLISH, OVERLAY),
            if (options.path == TerraceTemplate.Path.DEMOLISH) DEMOLISH else OVERLAY) {
            options = options.copy(path = if (it == DEMOLISH) TerraceTemplate.Path.DEMOLISH else TerraceTemplate.Path.OVERLAY)
            renderVoices()
        }, params())
        root.addView(caption("Con la demolizione si rifanno massetto e guaina, e il Nanoflex non serve. " +
            "Posa su posa: raschiatura, Geolite, aggrappante e Nanoflex con rete."))

        root.addView(context.geSectionLabel("Pareti"), params(GeSpace.LG))
        root.addView(context.geFilterRow(listOf(WALLS_NONE, WALLS_NORMAL, WALLS_ARMED), when (options.walls) {
            TerraceTemplate.Walls.NONE -> WALLS_NONE
            TerraceTemplate.Walls.NORMAL -> WALLS_NORMAL
            TerraceTemplate.Walls.ARMED -> WALLS_ARMED
        }) {
            options = options.copy(walls = when (it) {
                WALLS_NORMAL -> TerraceTemplate.Walls.NORMAL
                WALLS_ARMED -> TerraceTemplate.Walls.ARMED
                else -> TerraceTemplate.Walls.NONE
            })
            renderVoices()
        }, params())
        root.addView(caption("Rasatura normale oppure armata, poi fissativo e pittura."))

        root.addView(context.geSectionLabel("Misure"), params(GeSpace.LG))
        val inputs = linkedMapOf<TerraceTemplate.Measure, EditText>()
        listOf(TerraceTemplate.Measure.FLOOR to "Terrazza, m²", TerraceTemplate.Measure.SKIRTING to "Battiscopa, m",
            TerraceTemplate.Measure.WALLS to "Pareti, m²").forEach { (m, hint) ->
            val input = context.geInput(hint = hint, inputType = numberInput, initial = quantityOf(m).let { if (it > 0) money(it) else "" })
            inputs[m] = input
            root.addView(input, params(GeSpace.XS))
        }

        root.addView(context.geSectionLabel("Lavorazioni e prezzi"), params(GeSpace.LG))
        root.addView(caption("Togli la spunta a quello che non serve. Il prezzo vuoto si mette dopo nel carrello."))
        root.addView(voiceBox)
        renderVoices()

        root.addView(context.geLinkButton("Vedi tutta la scritta") {
            context.geBottomSheet(TerraceTemplate.TITLE.uppercase(Locale.ITALY), "Come la legge il cliente") { body, _ ->
                body.addView(TextView(context).apply {
                    text = TerraceTemplate.description(options, skip)
                    textSize = GeType.BODY_SM
                    setTextColor(Ge360Brand.Text)
                    setTextIsSelectable(true)
                })
            }.show()
        }, params(GeSpace.MD))

        fun parse(text: String): Double? = if (text.isBlank()) 0.0
            else SimpleEstimatePricing.parseNumber(text)?.takeIf { it.isFinite() && it >= 0.0 }

        fun save(sheet: android.app.Dialog) {
            val quantities = mutableMapOf<TerraceTemplate.Measure, Double>()
            for ((m, input) in inputs) {
                val q = parse(input.text.toString())
                if (q == null) { input.error = "Misura non valida"; return }
                quantities[m] = q
            }
            val active = TerraceTemplate.voices(options).filterNot { it.key in skip }
            if (active.isEmpty()) { Toast.makeText(context, "Spunta almeno una lavorazione", Toast.LENGTH_LONG).show(); return }
            val missing = active.map { it.measure }.distinct().filter { (quantities[it] ?: 0.0) <= 0.0 }
            if (missing.isNotEmpty()) {
                inputs[missing.first()]?.error = "Metti la misura"; return
            }
            val unitPrices = mutableMapOf<String, Double>()
            for (v in active) {
                val p = parse(prices[v.key].orEmpty())
                if (p == null) { Toast.makeText(context, "${v.title}: prezzo non valido", Toast.LENGTH_LONG).show(); return }
                unitPrices[v.key] = p
            }
            TerraceTemplate.apply(estimate, options, quantities, unitPrices, skip)
            sheet.dismiss()
            onApplied()
            Toast.makeText(context, "Terrazza nel preventivo: ${active.size} lavorazioni", Toast.LENGTH_LONG).show()
        }

        context.geBottomSheet(TerraceTemplate.TITLE, "Ogni lavorazione con il suo prezzo") { body, sheet ->
            body.addView(root)
            body.addView(context.gePrimaryButton(if (existing.isEmpty()) "Metti nel preventivo" else "Aggiorna la terrazza") {
                save(sheet)
            }, context.geButtonParams(GeSpace.LG))
            body.addView(context.geSecondaryButton("Annulla") { sheet.dismiss() }, context.geButtonParams())
        }.show()
    }

    private fun money(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString()
        else String.format(Locale.ITALY, "%.2f", v)
}
