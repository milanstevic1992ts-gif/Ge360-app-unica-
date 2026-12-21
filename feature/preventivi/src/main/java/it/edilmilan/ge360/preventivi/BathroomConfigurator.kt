package it.edilmilan.ge360.preventivi

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLinkButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import java.util.Locale
import java.util.UUID

/**
 * Vecchie voci del bagno, tenute per leggere i preventivi gia' fatti.
 * Il bagno nuovo e' [BathroomTemplate]. Configuratore storico per la ristrutturazione del bagno.
 *
 * Filosofia:
 * - lavorazioni normalmente presenti: già attive ma sempre disattivabili;
 * - scelte alternative: obbligatorie e mutuamente esclusive;
 * - lavorazioni fuori standard: disattivate finché l'utente non le abilita;
 * - nessun prezzo viene imposto dal configuratore;
 * - riaprendo il configuratore vengono preservati prezzi e modifiche delle voci ancora selezionate.
 */
data class BathroomWorkLine(
    val code: String,
    val title: String,
    val description: String,
    val unit: String,
    val category: String,
    val section: String = "Bagno",
    val references: List<String> = emptyList(),
    val enabledByDefault: Boolean = true
) {
    fun toEstimateItem(): EstimateItem = EstimateItem(
        ge360Id = UUID.randomUUID().toString(),
        priceListCode = code,
        section = section,
        room = "Bagno",
        category = category,
        name = title,
        description = buildString {
            append(description.trim())
            if (references.isNotEmpty()) {
                append("\n\nRiferimenti tecnici, ove applicabili: ")
                append(references.joinToString("; "))
                append('.')
            }
        },
        quantity = 1.0,
        unit = unit,
        unitPrice = 0.0,
        priceMode = if (unit in listOf("corpo", "forfait")) "body" else "unit",
        included = true,
        optional = false
    )
}

object BathroomWorkCatalog {
    const val VERSION = "2026.09.1"
    const val PREFIX = "BAGNO-"

    private fun cap(code: String, enabledByDefault: Boolean = true): BathroomWorkLine {
        val entry = requireNotNull(StandardWorkCatalog.byCode(code)) { "Voce capitolato mancante: $code" }
        return BathroomWorkLine(
            code = entry.code,
            title = entry.title,
            description = entry.description,
            unit = entry.unit,
            category = entry.group,
            section = "Bagno",
            references = entry.references,
            enabledByDefault = enabledByDefault
        )
    }

    val demolitionBath = BathroomWorkLine(
        code = "BAGNO-DEM-VASCA",
        title = "Rimozione della vasca esistente",
        description = "Rimozione controllata della vasca esistente e delle parti di rivestimento o muratura strettamente necessarie; separazione dei materiali, raccolta del materiale di risulta e preparazione della zona per le lavorazioni successive.",
        unit = "corpo",
        category = "Demolizioni bagno"
    )

    val demolitionShower = BathroomWorkLine(
        code = "BAGNO-DEM-DOCCIA",
        title = "Rimozione della doccia esistente",
        description = "Rimozione controllata del piatto doccia esistente e delle parti di rivestimento o muratura strettamente necessarie; separazione dei materiali, raccolta del materiale di risulta e preparazione della zona per le lavorazioni successive.",
        unit = "corpo",
        category = "Demolizioni bagno"
    )

    val floorDemolition = BathroomWorkLine(
        code = "BAGNO-PAV-DEM",
        title = "Demolizione del pavimento in piastrelle",
        description = "Demolizione controllata delle piastrelle del pavimento esistente, rimozione dei residui di adesivo incoerenti, raccolta del materiale di risulta e pulizia iniziale del fondo prima della verifica e regolarizzazione del supporto.",
        unit = "m²",
        category = "Pavimento bagno"
    )

    val floorOverlay = BathroomWorkLine(
        code = "BAGNO-PAV-SOVR",
        title = "Preparazione pavimento per posa in sovrapposizione",
        description = "Verifica della stabilità e adesione delle piastrelle esistenti; rimozione o ripristino degli elementi non idonei; pulizia accurata, sgrassaggio e rimozione di cere, detergenti, polvere e contaminanti; eventuale irruvidimento quando richiesto dal sistema di posa; applicazione di primer o promotore di adesione/aggrappante chimico compatibile con il supporto, con successivo rispetto dei consumi e dei tempi tecnici indicati dal produttore prima della posa delle nuove piastrelle.",
        unit = "m²",
        category = "Pavimento bagno",
        references = listOf("UNI 11493-1:2025", "UNI EN 12004-1:2017")
    )

    val baseLines: List<BathroomWorkLine> = listOf(
        cap("CAP-01"),
        BathroomWorkLine(
            code = "BAGNO-DEM-RIV",
            title = "Rimozione dei rivestimenti murari esistenti",
            description = "Demolizione controllata delle piastrelle e dei rivestimenti murari previsti, rimozione dei residui incoerenti, raccolta progressiva del materiale e prima pulizia del supporto.",
            unit = "m²",
            category = "Demolizioni bagno"
        ),
        BathroomWorkLine(
            code = "BAGNO-DEM-SAN",
            title = "Rimozione sanitari esistenti",
            description = "Rimozione dei sanitari e degli accessori previsti, movimentazione nell'area di cantiere, raccolta e predisposizione per il successivo trasporto e smaltimento secondo quanto previsto dal preventivo.",
            unit = "corpo",
            category = "Demolizioni bagno"
        ),
        cap("CAP-03"),
        cap("CAP-04"),
        cap("CAP-05"),
        cap("CAP-07"),
        cap("CAP-20"),
        cap("CAP-21"),
        cap("CAP-14"),
        cap("CAP-08"),
        cap("CAP-09"),
        cap("CAP-41"),
        cap("CAP-42")
    )

    val extraLines: List<BathroomWorkLine> = listOf(
        cap("CAP-22", false),
        cap("CAP-23", false),
        cap("CAP-24", false),
        cap("CAP-27", false),
        cap("CAP-33", false),
        cap("CAP-34", false),
        cap("CAP-15", false),
        cap("CAP-16", false),
        cap("CAP-17", false),
        cap("CAP-10", false),
        cap("CAP-37", false),
        cap("CAP-38", false),
        cap("CAP-39", false),
        cap("CAP-40", false)
    )

    fun floorLines(choice: BathroomFloorChoice): List<BathroomWorkLine> = when (choice) {
        BathroomFloorChoice.DEMOLISH -> listOf(floorDemolition, cap("CAP-12"))
        BathroomFloorChoice.OVERLAY -> listOf(floorOverlay)
    }

    fun wetAreaLine(choice: BathroomExistingWetArea): BathroomWorkLine = when (choice) {
        BathroomExistingWetArea.BATH -> demolitionBath
        BathroomExistingWetArea.SHOWER -> demolitionShower
    }

    val managedCodes: Set<String> by lazy {
        (baseLines + extraLines + listOf(demolitionBath, demolitionShower, floorDemolition, floorOverlay, cap("CAP-12")))
            .map { it.code }
            .toSet()
    }

    fun referencesFor(items: List<EstimateItem>): List<String> {
        val codes = items.map { it.priceListCode }.toSet()
        val all = baseLines + extraLines + listOf(demolitionBath, demolitionShower, floorDemolition, floorOverlay, cap("CAP-12"))
        val template = buildList {
            if (BathroomTemplate.MAIN_CODE in codes) {
                add("D.Lgs. 152/2006 e s.m.i., Parte IV — gestione dei rifiuti")
                add("UNI 11493-1:2025 — piastrellature ceramiche")
            }
            if (BathroomTemplate.OPTIONAL_PREFIX + "IMPERM" in codes) add("UNI EN 14891:2017 — impermeabilizzanti liquidi sotto piastrellatura")
        }
        return (all.filter { it.code in codes }.flatMap { it.references } + template).distinct()
    }
}

enum class BathroomExistingWetArea { BATH, SHOWER }
enum class BathroomFloorChoice { DEMOLISH, OVERLAY }

/**
 * Il bagno a corpo, tutto compreso, dal modello unico [BathroomTemplate].
 * Le vecchie voci del bagno ([BathroomWorkCatalog]) restano solo per i
 * preventivi gia' fatti: qui non si propongono piu'.
 */
object BathroomConfigurator {
    fun show(context: Context, estimate: EstimateRecord, onApplied: () -> Unit) {
        val previous = estimate.items.firstOrNull { it.priceListCode == BathroomTemplate.MAIN_CODE }
        var options = previous?.let { BathroomTemplate.decode(it.internalNote) } ?: BathroomTemplate.Options()
        val previousOptionals = estimate.items.filter { it.priceListCode.startsWith(BathroomTemplate.OPTIONAL_PREFIX) }
            .associate { it.priceListCode.removePrefix(BathroomTemplate.OPTIONAL_PREFIX) to it.unitPrice }
        val numberInput = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        fun money(v: Double) = if (v <= 0.0) "" else if (v % 1.0 == 0.0) v.toLong().toString()
            else String.format(Locale.ITALY, "%.2f", v)
        fun parse(text: String): Double? = SimpleEstimatePricing.parseNumber(text)?.takeIf { it.isFinite() && it >= 0.0 }
        fun caption(text: String) = TextView(context).apply {
            this.text = text
            textSize = GeType.CAPTION
            setTextColor(Ge360Brand.TextSecondary)
        }
        fun params(top: Int = GeSpace.SM) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(top) }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(caption("Lavori a corpo, comprensivi di tutte le voci. Allestimento, smaltimenti, trasporti e " +
            "pulizia sono compresi nel prezzo."))

        root.addView(context.geSectionLabel("Cosa si toglie"), params(GeSpace.LG))
        root.addView(context.geFilterRow(listOf("Vasca da bagno", "Piatto doccia"),
            if (options.wetArea == BathroomTemplate.WetArea.BATH) "Vasca da bagno" else "Piatto doccia") {
            options = options.copy(wetArea = if (it == "Vasca da bagno") BathroomTemplate.WetArea.BATH else BathroomTemplate.WetArea.SHOWER)
        }, params())

        root.addView(context.geSectionLabel("Compresi nel prezzo, se servono"), params(GeSpace.LG))
        fun trade(title: String, detail: String, on: Boolean, set: (Boolean) -> Unit) {
            root.addView(SwitchCompat(context).apply {
                text = title
                textSize = GeType.BODY
                isChecked = on
                setOnCheckedChangeListener { _, checked -> set(checked) }
            }, params())
            root.addView(caption(detail))
        }
        trade("Lavori idraulici", "Spento: l'idraulico è escluso e la voce resta nella nota.", options.plumbing) {
            options = options.copy(plumbing = it)
        }
        trade("Lavori elettrici", "Spento: l'elettricista è escluso e la voce resta nella nota.", options.electrical) {
            options = options.copy(electrical = it)
        }

        root.addView(context.geSectionLabel("Prezzo a corpo, tutto compreso"), params(GeSpace.LG))
        val priceInput = context.geInput(hint = "€", inputType = numberInput, initial = money(previous?.unitPrice ?: 0.0))
        root.addView(priceInput, params(GeSpace.XS))
        root.addView(caption("Puoi lasciarlo vuoto e metterlo dopo nel carrello."))

        root.addView(context.geSectionLabel("Opzionali · ognuno con il suo prezzo"), params(GeSpace.LG))
        root.addView(caption("Non entrano nel totale: il cliente li vede a parte e li sceglie lui."))
        val optionalRows = BathroomTemplate.optionals.map { opt ->
            val check = CheckBox(context).apply {
                text = opt.title
                textSize = GeType.BODY
                isChecked = opt.key in previousOptionals
            }
            val price = context.geInput(hint = "€", inputType = numberInput, initial = money(previousOptionals[opt.key] ?: 0.0))
            root.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(price, LinearLayout.LayoutParams(context.dp(GeTouch.COMFORTABLE * 2), ViewGroup.LayoutParams.WRAP_CONTENT))
            }, params(GeSpace.XS))
            Triple(opt, check, price)
        }

        root.addView(context.geLinkButton("Vedi tutta la scritta") {
            context.geBottomSheet(BathroomTemplate.TITLE.uppercase(Locale.ITALY), "Come la legge il cliente") { body, _ ->
                body.addView(TextView(context).apply {
                    text = BathroomTemplate.description(options) + "\n\nPREZZO A CORPO, TUTTO COMPRESO: " +
                        (parse(priceInput.text.toString())?.takeIf { it > 0.0 }?.let { money(it) + " €" } ?: "____ €")
                    textSize = GeType.BODY_SM
                    setTextColor(Ge360Brand.Text)
                    setTextIsSelectable(true)
                })
            }.show()
        }, params(GeSpace.MD))
        root.addView(caption("Per altri lavori usa «Aggiungi lavorazione» dal listino."))

        fun save(sheet: android.app.Dialog) {
            val price = priceInput.text.toString().let { if (it.isBlank()) 0.0 else parse(it) }
            if (price == null) { priceInput.error = "Prezzo non valido"; return }
            val chosen = linkedMapOf<String, Double>()
            for ((opt, check, input) in optionalRows) {
                if (!check.isChecked) continue
                val p = input.text.toString().let { if (it.isBlank()) 0.0 else parse(it) }
                if (p == null) { input.error = "Prezzo non valido"; return }
                chosen[opt.key] = p
            }
            BathroomTemplate.apply(estimate, options, price, chosen)
            sheet.dismiss()
            onApplied()
            Toast.makeText(context, if (chosen.isEmpty()) "Bagno a corpo nel preventivo"
                else "Bagno a corpo e ${chosen.size} opzionali nel preventivo", Toast.LENGTH_LONG).show()
        }

        context.geBottomSheet(BathroomTemplate.TITLE, "Lavori a corpo, tutto compreso") { body, sheet ->
            body.addView(root)
            body.addView(context.gePrimaryButton(if (previous == null) "Metti nel preventivo" else "Aggiorna il bagno") {
                save(sheet)
            }, context.geButtonParams(GeSpace.LG))
            body.addView(context.geSecondaryButton("Annulla") { sheet.dismiss() }, context.geButtonParams())
        }.show()
    }
}
