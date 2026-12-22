package it.edilmilan.ge360.preventivi

import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.doAfterTextChanged
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLinkButton
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geStatusRow
import java.util.Locale

/**
 * Pannello "Ambiente a corpo" ([RoomLump]): stanza, lavori da spuntare e un prezzo
 * solo. Lo aprono il preventivo semplice, il carrello e la scelta veloce.
 */
object RoomLumpConfigurator {
    private val ROOMS = listOf("Cucina", "Soggiorno", "Camera", "Corridoio", "Bagno", "Tutta la casa")
    private const val MAX_RESULTS = 12

    /** I tre servizi di ogni cantiere: allestimento e smaltimento gia' accesi. Usato anche dal rilievo. */
    fun addServiceSwitches(root: LinearLayout, spec: () -> RoomLump.Spec, change: (RoomLump.Spec) -> Unit) {
        val context = root.context
        fun row(title: String, on: Boolean, update: (Boolean) -> RoomLump.Spec) {
            root.addView(SwitchCompat(context).apply {
                text = title
                textSize = GeType.BODY
                setTextColor(Ge360Brand.Text)
                minimumHeight = context.dp(GeTouch.MINIMUM)
                isChecked = on
                setOnCheckedChangeListener { _, checked -> change(update(checked)) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        row("Allestimento cantiere", spec().setup) { spec().copy(setup = it) }
        row("Smaltimento rifiuti secondo normativa", spec().waste) { spec().copy(waste = it) }
        row("Pulizia finale", spec().cleaning) { spec().copy(cleaning = it) }
    }

    /** Il confronto con il listino, ridisegnato a ogni cambio. Usato anche dal rilievo. */
    fun showPriceCheck(box: LinearLayout, result: LumpPriceCheck.Result) {
        box.removeAllViews()
        box.addView(box.context.geStatusRow(result.title, result.detail, result.value, when (result.tone) {
            LumpPriceCheck.Tone.LOW -> GeTone.DANGER
            LumpPriceCheck.Tone.OK -> GeTone.SUCCESS
            else -> GeTone.NEUTRAL
        }))
        box.addView(TextView(box.context).apply {
            text = LumpPriceCheck.NOTE
            textSize = GeType.CAPTION
            setTextColor(Ge360Brand.TextSecondary)
        })
    }

    /**
     * [existing] apre una voce gia' nel preventivo; [preset] parte da lavori gia'
     * spuntati altrove. [onApply] riceve la voce pronta, [onRemove] c'e' solo se si puo' togliere.
     */
    fun show(
        context: Context,
        prices: List<PriceEntry>,
        rooms: List<String>,
        existing: EstimateItem? = null,
        preset: List<RoomLump.Work> = emptyList(),
        presetRoom: String = "",
        onRemove: (() -> Unit)? = null,
        onApply: (EstimateItem) -> Unit
    ) {
        val initial = RoomLump.normalized(existing?.let { RoomLump.decode(it.internalNote) } ?: RoomLump.Spec(preset))
        var services = initial.copy(works = emptyList())
        val chosen = linkedMapOf<String, RoomLump.Work>().apply { initial.works.forEach { put(it.key, it) } }
        fun spec() = services.copy(works = chosen.values.toList())

        // Capitolato e listino insieme, senza i lavori che hanno gia' il loro interruttore.
        val listed = prices.map { it.code }.toSet()
        val choices = prices.filter { it.active && it.name.isNotBlank() && it.code.isNotBlank() && RoomLump.offerable(it.code) }.map {
            QuickWorkChoice(it.code, it.name, QuickEstimateInput.catalogCategory(it.code, it.category), it.unit, null, it.category)
        } + StandardWorkCatalog.entries.filter { it.code !in listed && RoomLump.offerable(it.code) }.map {
            QuickWorkChoice(it.code, it.title, QuickEstimateInput.catalogCategory(it.code, it.group), it.unit, null, it.searchableText())
        }
        val groups = QuickEstimateInput.categoryCounts(choices).map { it.first }
        var group = groups.firstOrNull { it.startsWith("Demolizioni") } ?: groups.firstOrNull().orEmpty()

        fun params(top: Int = GeSpace.SM) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(top) }
        fun caption(text: String, warning: Boolean = false) = TextView(context).apply {
            this.text = text
            textSize = GeType.BODY_SM
            setTextColor(if (warning) Ge360Brand.Warning else Ge360Brand.TextSecondary)
        }

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        root.addView(context.geSectionLabel("Ambiente"), params(GeSpace.XS))
        val roomInput = context.geInput(hint = "Es. Cucina", initial = existing?.room ?: presetRoom,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        val roomOptions = (rooms.filter { it.isNotBlank() } + ROOMS).distinctBy { it.lowercase(Locale.ITALY) }
        root.addView(context.geFilterRow(roomOptions, roomInput.text.toString()) { roomInput.setText(it) }, params(GeSpace.XS))
        root.addView(roomInput, params())

        root.addView(context.geSectionLabel("Sempre compresi · togli se non servono"), params(GeSpace.MD))
        var refreshCheck: () -> Unit = {}
        addServiceSwitches(root, { services }) { services = it; refreshCheck() }

        val chosenLabel = context.geSectionLabel("")
        val chosenBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val search = context.geSearchInput("Cerca un lavoro, es. piastrelle")
        lateinit var redraw: () -> Unit

        fun check(title: String, detail: String, on: Boolean, toggle: () -> Unit) = CheckBox(context).apply {
            text = if (detail.isBlank()) title else "$title\n$detail"
            textSize = GeType.BODY
            setTextColor(Ge360Brand.Text)
            minimumHeight = context.dp(GeTouch.MINIMUM)
            isChecked = on
            setOnClickListener { toggle() }
        }

        redraw = {
            chosenLabel.text = when (chosen.size) {
                0 -> "Nessun lavoro scelto"
                1 -> "1 lavoro scelto"
                else -> "${chosen.size} lavori scelti"
            }
            chosenBox.removeAllViews()
            chosen.values.toList().forEach { work ->
                chosenBox.addView(check(work.title, "", true) { chosen.remove(work.key); redraw() }, params(0))
            }
            resultBox.removeAllViews()
            val text = search.text.toString()
            val found = QuickEstimateInput.search(choices, text, if (text.isBlank()) group else "Tutte", emptyList())
            // Le righe spuntate restano al loro posto: la lista non si sposta sotto il dito.
            found.take(if (text.isBlank()) found.size else MAX_RESULTS).forEach { choice ->
                resultBox.addView(check(choice.name, WorkDescriptions.short(choice.code, choice.name), choice.code in chosen) {
                    if (chosen.remove(choice.code) == null) chosen[choice.code] = RoomLump.Work(choice.code, choice.name)
                    redraw()
                }, params(0))
            }
            if (text.isNotBlank()) resultBox.addView(context.geLinkButton("+ Aggiungi «${text.trim()}» come lavoro libero") {
                val work = RoomLump.Work("", text.trim().replaceFirstChar { it.titlecase(Locale.ITALY) })
                chosen[work.key] = work
                search.setText("")
            }, params(GeSpace.XS))
            refreshCheck()
        }

        root.addView(context.geSectionLabel("Lavori da fare"), params(GeSpace.MD))
        root.addView(search, params())
        root.addView(context.geFilterRow(groups, group) { group = it; if (search.text.isNotBlank()) search.setText("") else redraw() }, params())
        root.addView(resultBox, params(GeSpace.XS))
        root.addView(chosenLabel, params(GeSpace.MD))
        root.addView(chosenBox, params(0))
        search.doAfterTextChanged { redraw() }
        redraw()

        root.addView(context.geSectionLabel("Prezzo unico a corpo"), params(GeSpace.LG))
        val price = context.geInput(hint = "€", inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = SimpleEstimatePricing.inputText(existing?.unitPrice ?: 0.0, decimals = false))
        root.addView(price, params(GeSpace.XS))
        root.addView(caption("Vale per tutti i lavori spuntati. Puoi lasciarlo vuoto e metterlo dopo."), params(GeSpace.XS))
        val surveyed = existing?.let { SurveyEstimateLinks.surfacesOfItem(it) }.orEmpty()
        if (surveyed.isEmpty()) {
            root.addView(context.geSectionLabel("m² della stanza · facoltativi"), params(GeSpace.MD))
            val area = context.geInput(hint = "Es. 18", inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                initial = SimpleEstimatePricing.inputText(services.roomArea, decimals = false))
            area.doAfterTextChanged {
                services = services.copy(roomArea = SimpleEstimatePricing.parseNumber(it?.toString().orEmpty()) ?: 0.0)
                refreshCheck()
            }
            root.addView(area, params(GeSpace.XS))
        }
        val checkBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(checkBox, params())
        refreshCheck = {
            if (chosen.isEmpty()) checkBox.removeAllViews()
            else showPriceCheck(checkBox, LumpPriceCheck.check(spec(), prices, surveyed,
                SimpleEstimatePricing.parseNumber(price.text.toString())))
        }
        price.doAfterTextChanged { refreshCheck() }
        refreshCheck()
        val error = caption("", warning = true)
        root.addView(error, params(GeSpace.XS))

        root.addView(context.geLinkButton("Vedi come lo legge il cliente") {
            context.geBottomSheet(RoomLump.TITLE, roomInput.text.toString().trim()) { body, _ ->
                body.addView(TextView(context).apply {
                    text = RoomLump.description(spec())
                    textSize = GeType.BODY_SM
                    setTextColor(Ge360Brand.Text)
                    setTextIsSelectable(true)
                })
            }.show()
        }, params())

        context.geBottomSheet("Ambiente a corpo", "Tanti lavori, un prezzo solo") { body, sheet ->
            body.addView(root)
            body.addView(context.gePrimaryButton(if (existing == null) "Metti nel preventivo" else "Aggiorna") {
                val raw = price.text.toString()
                val value = SimpleEstimatePricing.parseNumber(raw)
                when {
                    chosen.isEmpty() -> error.text = "Spunta almeno un lavoro"
                    raw.isNotBlank() && value == null -> error.text = "Prezzo non valido: correggilo o lascialo vuoto"
                    else -> {
                        val item = RoomLump.item(spec(), roomInput.text.toString(), value, existing)
                        sheet.dismiss()
                        onApply(item)
                    }
                }
            }, context.geButtonParams(GeSpace.MD))
            if (onRemove != null) body.addView(context.geSecondaryButton("Togli dal preventivo") {
                sheet.dismiss()
                onRemove()
            }, context.geButtonParams())
            body.addView(context.geSecondaryButton("Annulla") { sheet.dismiss() }, context.geButtonParams())
        }.show()
    }
}
