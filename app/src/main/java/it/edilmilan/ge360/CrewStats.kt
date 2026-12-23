package it.edilmilan.ge360

import org.json.JSONArray
import org.json.JSONObject
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Giornate e resa come le calcola il server. Solo lettura, senza Android, con test. */
internal data class CrewStats(
    val people: List<Person>, val sites: List<SiteYield>, val slow: List<Slow>, val lost: List<Pair<String, Int>>,
    /** Resa abituale di una giornata, in centesimi. Manca finche' i cantieri finiti sono pochi. */
    val usualPerDay: Long?, val neededSites: Int, val neededDays: Int
) {
    data class Person(val id: String, val name: String, val days: Double, val full: Int, val part: Int,
                      val months: List<Pair<String, Double>>, val works: List<Pair<String, Double>>,
                      val index: Int?, val yieldSites: Int, val yieldDays: Double)
    data class SiteYield(val title: String, val days: Double, val perDay: Long, val finished: Boolean,
                         /** Giornate che il prezzo regge alla resa abituale, e quante ne servono di questo passo. */
                         val budget: Double? = null, val expected: Double? = null, val over: Boolean = false)
    data class Slow(val title: String, val phase: String, val days: Double, val usual: Double)

    val totalDays: Double get() = people.sumOf { it.days }

    companion object {
        const val UNKNOWN = "Non indicato"

        fun parse(o: JSONObject) = CrewStats(
            people = rows(o, "people").map { p ->
                Person(p.getString("id"), p.optString("name").ifBlank { UNKNOWN }, p.optDouble("days", 0.0), p.optInt("fullDays"), p.optInt("partDays"),
                    rows(p, "months").map { month(it.optString("month")) to it.optDouble("days", 0.0) }.asReversed(),
                    rows(p, "works").map { it.optString("phase") to it.optDouble("days", 0.0) },
                    if (p.isNull("siteYieldIndex")) null else p.optInt("siteYieldIndex"), p.optInt("yieldSites"), p.optDouble("yieldDays", 0.0))
            },
            sites = rows(o, "sites").map { SiteYield(it.optString("title").ifBlank { "Cantiere" }, it.optDouble("days", 0.0), it.optLong("perDayCents"), it.optBoolean("finished"),
                number(it, "budgetDays"), number(it, "expectedDays"), it.optString("daysState") == "over") },
            slow = rows(o, "slowPhases").map { Slow(it.optString("title").ifBlank { "Cantiere" }, it.optString("phase"), it.optDouble("days", 0.0), it.optDouble("usualDays", 0.0)) },
            lost = rows(o, "lostDays").map { it.optString("reason") to it.optInt("days") },
            usualPerDay = if (o.isNull("usualPerDayCents")) null else o.optLong("usualPerDayCents"),
            neededSites = o.optJSONObject("needed")?.optInt("finishedSites", 3) ?: 3,
            neededDays = o.optJSONObject("needed")?.optInt("personDays", 10) ?: 10)

        private fun rows(o: JSONObject, key: String): List<JSONObject> =
            (o.optJSONArray(key) ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }

        private fun number(o: JSONObject, key: String): Double? = if (o.isNull(key)) null else o.optDouble(key).takeIf { it.isFinite() }

        private fun month(raw: String): String = runCatching {
            YearMonth.parse(raw).let { it.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.ITALIAN).replaceFirstChar { c -> c.uppercase() } + " " + it.year }
        }.getOrDefault(raw)

        /** 11 e 11,5: mezza giornata si legge, i centesimi di giornata no. */
        fun days(value: Double): String = (Math.round(value * 2) / 2.0).let { half ->
            if (half == Math.floor(half)) half.toLong().toString() else half.toString().replace('.', ',')
        }

        /** Vuoto se manca il confronto: cantiere finito o ancora pochi dati. */
        fun budgetLabel(site: SiteYield): String = site.budget?.let { budget ->
            val base = "${days(site.days)} su ${days(budget)} giornate che il prezzo regge"
            if (site.expected == null) base else "$base · di questo passo ne servono ${days(site.expected)}"
        }.orEmpty()

        fun daysLabel(value: Double): String = days(value).let { if (it == "1") "1 giornata" else "$it giornate" }
    }
}
