package it.edilmilan.ge360.spese

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Where the money goes and where the month, the next ones and the year are heading. Read only. */
class ExpenseInsightsActivity : BaseGeActivity() {
    private lateinit var content: LinearLayout
    private val loader = GeReadLoader<Data>()
    private var scope = SCOPE_ALL
    private var numbers = false
    private var horizon = HORIZONS[1]
    private var shown: Data? = null

    /** Everything on screen, calculated in background. */
    private class Data(
        val today: LocalDate, val empty: Boolean, val trend: ExpenseForecast.Trend, val end: ExpenseForecast.MonthEnd,
        val months: List<ExpenseForecast.MonthTotal>, val future: List<ExpenseForecast.Future>, val days: List<Long>,
        val categories: List<ExpenseForecast.CategoryTrend>, val yearToDate: Long, val yearEnd: Long?, val words: List<String>,
        val projection: List<ExpenseForecast.Step>
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope = savedInstanceState?.getString("insight_scope")?.takeIf { it in SCOPES } ?: SCOPE_ALL
        numbers = savedInstanceState?.getBoolean("insight_numbers") ?: false
        horizon = savedInstanceState?.getInt("insight_horizon")?.takeIf { it in HORIZONS } ?: horizon
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.XL))
        }
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@ExpenseInsightsActivity, "Andamento", "Grafici e proiezioni delle spese", onBack = { finish() }))
            addView(geFilterRow(SCOPES, scope) { choice -> scope = choice; reload() })
            addView(ScrollView(this@ExpenseInsightsActivity).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("insight_scope", scope)
        outState.putBoolean("insight_numbers", numbers)
        outState.putInt("insight_horizon", horizon)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() { super.onResume(); reload() }
    override fun onDestroy() { loader.cancel(); super.onDestroy() }

    private fun reload() {
        val app = applicationContext
        val chosen = scope
        if (shown == null) { content.removeAllViews(); content.addView(geSignatureText("Calcolo in corso…")) }
        loader.submit(work = { read(FinanceStore(app).use { it.all() }, chosen) }) { outcome ->
            if (geIsAlive()) outcome.onSuccess { shown = it; render(it) }.onFailure { error ->
                shown = null
                content.removeAllViews()
                content.addView(geEmptyState("Dati non leggibili", "Nessun dato è stato modificato.\n" + error.message.orEmpty().take(140), "Riprova") { reload() })
            }
        }
    }

    private fun read(all: List<FinanceRecord>, chosen: String): Data {
        val today = LocalDate.now()
        val month = YearMonth.from(today)
        val archive = ExpenseForecast.Archive(when (chosen) {
            SCOPE_COMPANY -> all.filter { it.scope == FinanceScope.BUSINESS }
            SCOPE_PERSONAL -> all.filter { it.scope == FinanceScope.PRIVATE }
            else -> all
        })
        val end = archive.monthEnd(today)
        val categories = archive.categories(today)
        // Months before the first movement are not shown as zero: there was no register yet.
        val months = (11L downTo 0L).map { archive.total(month.minusMonths(it)) }
            .dropWhile { it.expenseCents == 0L && it.incomeCents == 0L }.ifEmpty { listOf(archive.total(month)) }
        val future = archive.future(today, 3)
        return Data(today, archive.isEmpty, archive.trend(month, today), end, months, future, archive.days(month), categories,
            archive.yearToDate(today), archive.yearEnd(today), words(archive, today, end, categories),
            archive.projection(today, HORIZONS.max()))
    }

    /** At most five sentences, each from a number that can be checked in the list. */
    private fun words(archive: ExpenseForecast.Archive, today: LocalDate, end: ExpenseForecast.MonthEnd,
                      categories: List<ExpenseForecast.CategoryTrend>): List<String> {
        val month = YearMonth.from(today)
        val out = mutableListOf<String>()
        archive.trend(month, today).usual.getOrNull(today.dayOfMonth - 1)?.takeIf { it > 0 }?.let { usual ->
            val change = Math.round((end.spentCents - usual) * 100.0 / usual)
            out += when {
                change >= 10 -> "Finora hai speso il $change% in più di un mese normale allo stesso giorno."
                change <= -10 -> "Finora hai speso il ${-change}% in meno di un mese normale allo stesso giorno."
                else -> "Finora sei in linea con un mese normale."
            }
        }
        categories.filter { it.usualCents > 0 && it.differenceCents >= 5000 && it.cents * 4 >= it.usualCents * 5 }.maxByOrNull { it.differenceCents }
            ?.let { out += "${it.category}: ${wholeEuro(it.differenceCents)} sopra il solito." }
        archive.largest(month)?.let { row ->
            val note = ExpenseOverview.readableNote(row.note).lineSequence().firstOrNull().orEmpty().take(50)
            out += "La spesa più alta del mese: ${wholeEuro(EconomicEngine.cents(row.amount))}, ${note.ifBlank { row.category }}."
        }
        archive.heaviestWeekday(today)?.let { (day, average) ->
            out += "Il giorno più caro è di solito ${day.getDisplayName(TextStyle.FULL, Locale.ITALY)}: ${wholeEuro(average)} in media."
        }
        archive.averageNet(today)?.takeIf { archive.history(month).any { past -> archive.total(past).incomeCents > 0 } }?.let { net ->
            out += if (net >= 0) "Negli ultimi mesi restano in media ${wholeEuro(net)} al mese, dalle entrate segnate qui."
                else "Negli ultimi mesi escono in media ${wholeEuro(-net)} al mese più di quanti ne entrano, secondo le entrate segnate qui."
        }
        return out
    }

    private fun render(data: Data) {
        content.removeAllViews()
        if (data.empty) {
            content.addView(geEmptyState("Ancora nessuna spesa", "I grafici si riempiono da soli quando segni le spese."))
            return
        }
        monthCard(data)
        projectionCard(data)
        tiles(data)
        if (data.words.isNotEmpty()) section("In breve") { box ->
            data.words.forEach { box.addView(geSignatureText(it, GeType.BODY, true), spaced()) }
        }
        monthsCard(data)
        daysCard(data)
        if (data.categories.isNotEmpty()) categoriesCard(data)
        if (data.months.any { it.incomeCents > 0 }) balanceCard(data)
        content.addView(geSecondaryButton(if (numbers) "Nascondi i numeri" else "Vedi i numeri") { numbers = !numbers; render(data) }, spaced())
        if (numbers) numbersCard(data)
        section("Come sono calcolate le stime") { box ->
            box.addView(geSignatureText("Per i giorni che mancano si prende quanto hai speso negli stessi giorni dei mesi completi passati, al massimo sei. " +
                "Vale il valore di mezzo, così una spesa eccezionale non sposta tutto. I prossimi mesi e la fine dell'anno seguono il livello recente.\n\n" +
                "Le stime non conoscono i lavori futuri, le ferie e le spese non ancora segnate.", GeType.BODY_SM), spaced())
        }
    }

    private fun section(title: String, subtitle: String? = null, build: (LinearLayout) -> Unit) =
        content.addView(geSectionCard(title, subtitle, content = build), spaced())

    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) }

    /** Chart plus the line that explains the element touched. */
    private fun LinearLayout.chart(view: ExpenseChart, hint: String, describe: (Int) -> String) {
        val line = geSignatureText(hint, GeType.BODY_SM).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        view.onPick = { index -> line.text = describe(index); line.setTextColor(Ge360Brand.Text) }
        addView(view, spaced())
        addView(line, spaced())
        view.animateIn()
    }

    private fun LinearLayout.legend(vararg items: Pair<String, Int>) = addView(LinearLayout(context).apply {
        items.forEach { (name, color) ->
            addView(View(context).apply { background = context.brandRounded(color, color, 3, 0) }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { gravity = Gravity.CENTER_VERTICAL })
            addView(geSignatureText(name, GeType.CAPTION), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(GeSpace.XS); marginEnd = dp(GeSpace.MD) })
        }
    }, spaced())

    private fun monthCard(data: Data) {
        val end = data.end
        val estimated = end.method != ExpenseForecast.Method.NONE
        content.addView(geSectionCard { box ->
            box.addView(geSignatureText(if (estimated) "A fine ${monthName(data.trend.month)} spenderai circa" else "Speso a ${monthName(data.trend.month)}", GeType.BODY_SM))
            box.addView(geSignatureText(wholeEuro(if (estimated) end.expectedCents else end.spentCents), 34f, true))
            box.addView(geSignatureText(when (end.method) {
                ExpenseForecast.Method.HISTORY -> (if (end.lowCents == end.highCents) "" else "Tra ${wholeEuro(end.lowCents)} e ${wholeEuro(end.highCents)}. ") +
                    "Stima dagli ultimi ${end.months} mesi; finora ${wholeEuro(end.spentCents)}."
                ExpenseForecast.Method.PACE -> "Stima grezza dal ritmo di questo mese: servono almeno due mesi completi per una più affidabile. Finora ${wholeEuro(end.spentCents)}."
                ExpenseForecast.Method.NONE -> "La stima arriva dopo una settimana di spese segnate."
            }, GeType.BODY_SM))
            box.legend(*listOfNotNull("Questo mese" to ChartInk.company,
                if (estimated) "Stima" to ChartInk.faded(ChartInk.company, 90) else null,
                if (data.trend.usual.isNotEmpty()) "Mese normale" to Ge360Brand.TextSecondary else null).toTypedArray())
            box.chart(MonthTrendChart(this, data.trend, 210), "Tocca il grafico per vedere un giorno.") { index ->
                val usual = data.trend.usual.getOrNull(index)
                val now = data.trend.current.getOrNull(index)
                "Al ${index + 1} ${monthName(data.trend.month)}: " + listOfNotNull(now?.let { "speso ${wholeEuro(it)}" },
                    usual?.let { "mese normale ${wholeEuro(it)}" }).joinToString(" · ").ifBlank { "nessun dato" }
            }
        })
    }

    private fun projectionCard(data: Data) = section("Proiezioni future", "Quanto uscirà ed entrerà da oggi in avanti") { box ->
        if (data.projection.isEmpty()) {
            box.addView(geSignatureText("Arrivano con 3 mesi completi di spese segnate. Adesso sono ${data.end.months}.", GeType.BODY_SM), spaced())
            return@section
        }
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(geFilterRow(HORIZONS.map { "$it mesi" }, "$horizon mesi") { choice ->
            horizon = HORIZONS.first { "$it mesi" == choice }
            projection(holder, data)
        })
        box.addView(holder)
        projection(holder, data)
    }

    /** Only this part changes with the horizon: the rest of the screen stays where it is. */
    private fun projection(box: LinearLayout, data: Data) {
        box.removeAllViews()
        val steps = data.projection.take(horizon + 1)
        val last = steps.last()
        box.addView(geSignatureText("Da oggi a fine ${monthName(last.month)} ${last.month.year} spenderai circa", GeType.BODY_SM), spaced())
        box.addView(geSignatureText(wholeEuro(last.expectedCents), 30f, true))
        box.addView(geSignatureText("Da ${wholeEuro(last.lowCents)}, se ogni mese fosse leggero, a ${wholeEuro(last.highCents)}, se fosse pesante.", GeType.BODY_SM))
        last.incomeCents?.let { income ->
            val net = income - last.expectedCents
            box.addView(geSignatureText("Entrate circa ${wholeEuro(income)}: " +
                if (net >= 0) "resterebbero ${wholeEuro(net)}." else "mancherebbero ${wholeEuro(-net)}.", GeType.BODY, true), spaced())
        }
        box.legend(*listOfNotNull("Uscite" to ChartInk.company, "Tra minimo e massimo" to ChartInk.faded(ChartInk.company, 90),
            if (last.incomeCents != null) "Entrate" to Ge360Brand.Text else null).toTypedArray())
        box.chart(ProjectionChart(this, steps), "Tocca un mese per vedere quanto avrai speso fino a lì.") { index ->
            val step = steps[index]
            "A fine ${monthName(step.month)} ${step.month.year}: uscite ${wholeEuro(step.expectedCents)}" +
                (step.incomeCents?.let { " · entrate ${wholeEuro(it)} · differenza ${wholeEuro(it - step.expectedCents)}" } ?: "")
        }
        if (last.incomeCents == null) box.addView(geSignatureText("Le entrate non si vedono perché ne sono segnate troppo poche.", GeType.CAPTION), spaced())
    }

    private fun tiles(data: Data) {
        fun tile(label: String, value: String, note: String) = geSectionCard { box ->
            box.addView(geSignatureText(label, GeType.CAPTION))
            box.addView(geSignatureText(value, GeType.H2, true))
            box.addView(geSignatureText(note, GeType.CAPTION))
        }
        content.addView(geStatRow(
            tile("Al giorno, finora", wholeEuro(data.end.spentCents / data.today.dayOfMonth), "media di questo mese"),
            data.future.firstOrNull()?.let { tile("Un mese normale", wholeEuro(it.expectedCents), "tra ${wholeEuro(it.lowCents)} e ${wholeEuro(it.highCents)}") }
                ?: tile("Un mese normale", "—", "servono 3 mesi completi")), spaced())
        content.addView(geStatRow(
            tile("Dal 1° gennaio", wholeEuro(data.yearToDate), "spese segnate nel ${data.today.year}"),
            tile("Fine ${data.today.year}", data.yearEnd?.let { "≈ " + wholeEuro(it) } ?: "—", if (data.yearEnd == null) "servono più mesi" else "stima")), spaced())
    }

    private fun monthsCard(data: Data) = section("Mese per mese", if (data.future.isEmpty()) "Le stime dei prossimi mesi arrivano con 3 mesi completi" else "Tratteggiati: stima dei prossimi 3 mesi") { box ->
        val personal = data.months.any { it.personalCents > 0 }
        val company = data.months.any { it.businessCents > 0 }
        box.legend(*listOfNotNull(if (company) "Aziendali" to ChartInk.company else null, if (personal) "Personali" to ChartInk.personal else null,
            if (data.future.isEmpty()) null else "Stima" to ChartInk.faded(Ge360Brand.TextSecondary, 110)).toTypedArray())
        val usual = data.future.firstOrNull()?.expectedCents
        box.chart(MonthsChart(this, data.months, data.future, usual),
            (usual?.let { "Linea tratteggiata: mese normale, ${wholeEuro(it)}. " } ?: "") + "Tocca un mese per i dettagli.") { index ->
            data.months.getOrNull(index)?.let { month ->
                monthLabel(month.month) + ": ${wholeEuro(month.expenseCents)}" +
                    (if (month.businessCents > 0 && month.personalCents > 0) " · aziendali ${wholeEuro(month.businessCents)} · personali ${wholeEuro(month.personalCents)}" else "") +
                    (if (month.month == YearMonth.from(data.today)) " finora" else "")
            } ?: data.future[index - data.months.size].let { "${monthLabel(it.month)}: stima ${wholeEuro(it.expectedCents)}, tra ${wholeEuro(it.lowCents)} e ${wholeEuro(it.highCents)}" }
        }
    }

    private fun daysCard(data: Data) = section("I giorni di ${monthName(data.trend.month)}", "Più il colore è pieno, più hai speso") { box ->
        box.chart(DaysChart(this, data.trend.month, data.days, data.today.dayOfMonth), "Tocca un giorno.") { index ->
            val cents = data.days[index]
            data.trend.month.atDay(index + 1).format(DAY) + ": " + if (cents == 0L) "nessuna spesa" else wholeEuro(cents)
        }
    }

    private fun categoriesCard(data: Data) {
        val compared = data.categories.any { it.usualCents > 0 }
        section("Dove vanno i soldi", if (compared) "La tacca è un mese normale allo stesso giorno" else null) { box ->
            val rows = data.categories.take(MAX_CATEGORIES)
            val top = rows.maxOf { maxOf(it.cents, it.usualCents) }
            rows.forEach { item ->
                box.addView(LinearLayout(this).apply {
                    addView(geSignatureText(item.category, GeType.BODY, true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(geSignatureText(wholeEuro(item.cents), GeType.BODY, true), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(GeSpace.SM) })
                }, spaced())
                box.addView(UsualBar(this, item.cents, item.usualCents, top), LinearLayout.LayoutParams(-1, -2))
                if (compared) box.addView(geSignatureText(difference(item), GeType.CAPTION))
            }
            if (data.categories.size > MAX_CATEGORIES) box.addView(geSignatureText("Altre categorie: " +
                wholeEuro(data.categories.drop(MAX_CATEGORIES).sumOf { it.cents }), GeType.BODY_SM), spaced())
        }
    }

    private fun difference(item: ExpenseForecast.CategoryTrend): String = when {
        item.usualCents == 0L -> "di solito niente a questo punto del mese"
        Math.abs(item.differenceCents) * 10 < item.usualCents -> "come al solito"
        item.differenceCents > 0 -> "${wholeEuro(item.differenceCents)} più del solito"
        else -> "${wholeEuro(-item.differenceCents)} meno del solito"
    }

    private fun balanceCard(data: Data) = section("Quanto resta", "Entrate meno uscite, mese per mese") { box ->
        val months = data.months.takeLast(MAX_BALANCE)
        box.chart(BalanceChart(this, months), "Sopra la linea sono entrati più soldi, sotto ne sono usciti di più. Conta solo le entrate segnate in Spese.") { index ->
            months[index].let { "${monthLabel(it.month)}: entrate ${wholeEuro(it.incomeCents)}, uscite ${wholeEuro(it.expenseCents)}, differenza ${wholeEuro(it.netCents)}" }
        }
    }

    /** The same data without colours and shapes. */
    private fun numbersCard(data: Data) = section("I numeri") { box ->
        fun row(vararg cells: String, strong: Boolean = false) = box.addView(LinearLayout(this).apply {
            cells.forEachIndexed { index, value ->
                addView(geSignatureText(value, GeType.BODY_SM, strong).apply<TextView> { if (index > 0) gravity = Gravity.END },
                    LinearLayout.LayoutParams(0, -2, if (index == 0) 1.2f else 1f))
            }
        }, spaced())
        row("Mese", "Uscite", "Entrate", "Resta", strong = true)
        data.months.reversed().forEach { row(shortMonth(it.month) + " " + it.month.year, wholeEuro(it.expenseCents), wholeEuro(it.incomeCents), wholeEuro(it.netCents)) }
        if (data.future.isNotEmpty()) {
            row("Stima", "Circa", "Minimo", "Massimo", strong = true)
            data.projection.lastOrNull()?.let { box.addView(geSignatureText("Da oggi, somma fino a fine mese", GeType.BODY_SM), spaced()) }
            data.projection.forEach { row(shortMonth(it.month) + " " + it.month.year, wholeEuro(it.expectedCents), wholeEuro(it.lowCents), wholeEuro(it.highCents)) }
            box.addView(geSignatureText("Un mese alla volta", GeType.BODY_SM), spaced())
            data.future.forEach { row(shortMonth(it.month) + " " + it.month.year, wholeEuro(it.expectedCents), wholeEuro(it.lowCents), wholeEuro(it.highCents)) }
        }
    }

    private fun monthName(month: YearMonth): String = month.month.getDisplayName(TextStyle.FULL, Locale.ITALY)
    private fun monthLabel(month: YearMonth): String = monthName(month).replaceFirstChar { it.titlecase(Locale.ITALY) } + " " + month.year

    companion object {
        private const val SCOPE_ALL = "Tutte"
        private const val SCOPE_COMPANY = "Aziendali"
        private const val SCOPE_PERSONAL = "Personali"
        private val SCOPES = listOf(SCOPE_ALL, SCOPE_COMPANY, SCOPE_PERSONAL)
        private val HORIZONS = listOf(3, 6, 12)
        private const val MAX_CATEGORIES = 8
        private const val MAX_BALANCE = 6
        private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALY)
    }
}
