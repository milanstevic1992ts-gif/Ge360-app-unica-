package it.edilmilan.ge360.spese

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * Where the spending is going, from what was really recorded.
 *
 * No model to trust blindly: the rest of the month is what was usually spent in the same days of the
 * previous months. The median is used because one exceptional purchase must not move every estimate.
 */
internal object ExpenseForecast {
    const val HISTORY_MONTHS = 6
    private const val MIN_MONTHS_FOR_MONTH_END = 2
    private const val MIN_MONTHS_FOR_FUTURE = 3
    private const val MIN_DAYS_FOR_PACE = 7

    /** HISTORY: from past months. PACE: only this month's rhythm, a rough guess. NONE: too little data. */
    enum class Method { HISTORY, PACE, NONE }

    data class MonthEnd(val spentCents: Long, val expectedCents: Long, val lowCents: Long, val highCents: Long,
                        val method: Method, val months: Int)
    data class MonthTotal(val month: YearMonth, val businessCents: Long, val personalCents: Long, val incomeCents: Long) {
        val expenseCents: Long get() = businessCents + personalCents
        val netCents: Long get() = incomeCents - expenseCents
    }
    data class Future(val month: YearMonth, val expectedCents: Long, val lowCents: Long, val highCents: Long)
    /** Sum from today to the end of [month]. Income is null when it is recorded too rarely to say anything. */
    data class Step(val month: YearMonth, val expectedCents: Long, val lowCents: Long, val highCents: Long, val incomeCents: Long?)
    data class CategoryTrend(val category: String, val cents: Long, val usualCents: Long) { val differenceCents: Long get() = cents - usualCents }
    data class Trend(val month: YearMonth, val current: List<Long>, val usual: List<Long>, val end: MonthEnd?)

    private class Entry(val day: LocalDate, val cents: Long, val row: FinanceRecord)

    /** Rows parsed once; a movement with an unreadable date is left out of the analysis, never of the totals. */
    class Archive(rows: List<FinanceRecord>) {
        private val entries = rows.mapNotNull { row ->
            runCatching { LocalDate.parse(row.date) }.getOrNull()?.let { Entry(it, EconomicEngine.cents(row.amount), row) }
        }
        private val expenses = entries.filter { it.row.type == FinanceType.EXPENSE }
        private val byMonth = expenses.groupBy { YearMonth.from(it.day) }
        private val firstDay: LocalDate? = expenses.minOfOrNull { it.day }

        val isEmpty: Boolean get() = expenses.isEmpty()

        fun day(day: LocalDate): Long = byMonth[YearMonth.from(day)].orEmpty().filter { it.day == day }.sumOf { it.cents }

        fun days(month: YearMonth): List<Long> {
            val out = LongArray(month.lengthOfMonth())
            byMonth[month].orEmpty().forEach { out[it.day.dayOfMonth - 1] += it.cents }
            return out.toList()
        }

        fun total(month: YearMonth): MonthTotal {
            val rows = entries.filter { YearMonth.from(it.day) == month }
            fun sum(test: (FinanceRecord) -> Boolean) = rows.filter { test(it.row) }.sumOf { it.cents }
            return MonthTotal(month, sum { it.type == FinanceType.EXPENSE && it.scope == FinanceScope.BUSINESS },
                sum { it.type == FinanceType.EXPENSE && it.scope == FinanceScope.PRIVATE }, sum { it.type == FinanceType.INCOME })
        }

        /**
         * Complete months before [month], latest first. The month in which the register was started is
         * partial, and a month without movements means that nothing was recorded, not that nothing was spent.
         */
        fun history(month: YearMonth, limit: Int = HISTORY_MONTHS): List<YearMonth> {
            val first = firstDay ?: return emptyList()
            val start = if (first.dayOfMonth <= 3) YearMonth.from(first) else YearMonth.from(first).plusMonths(1)
            return generateSequence(month.minusMonths(1)) { it.minusMonths(1) }.takeWhile { !it.isBefore(start) }
                .take(limit * 2).filter { byMonth.containsKey(it) }.take(limit).toList()
        }

        fun monthEnd(today: LocalDate): MonthEnd {
            val month = YearMonth.from(today)
            val days = days(month)
            val spent = days.take(today.dayOfMonth).sum()
            // Movements already written with a future date are certain, not estimated.
            val planned = days.drop(today.dayOfMonth).sum()
            val past = history(month)
            if (past.size >= MIN_MONTHS_FOR_MONTH_END) {
                val rest = past.map { days(it).drop(today.dayOfMonth).sum() }
                val (low, high) = range(rest)
                return MonthEnd(spent, spent + maxOf(median(rest), planned), spent + maxOf(low, planned), spent + maxOf(high, planned), Method.HISTORY, past.size)
            }
            if (today.dayOfMonth >= MIN_DAYS_FOR_PACE && spent > 0) {
                val pace = maxOf(spent * month.lengthOfMonth() / today.dayOfMonth, spent + planned)
                return MonthEnd(spent, pace, pace, pace, Method.PACE, past.size)
            }
            return MonthEnd(spent, spent + planned, spent + planned, spent + planned, Method.NONE, past.size)
        }

        /** Same level as the recent months; null when they are too few to say anything. */
        fun future(today: LocalDate, count: Int): List<Future> {
            val past = history(YearMonth.from(today))
            if (past.size < MIN_MONTHS_FOR_FUTURE) return emptyList()
            val totals = past.map { days(it).sum() }
            val (low, high) = range(totals)
            return (1..count).map { Future(YearMonth.from(today).plusMonths(it.toLong()), median(totals), low, high) }
        }

        /** From tomorrow on: the rest of this month, then [count] whole months, summed one after the other. */
        fun projection(today: LocalDate, count: Int): List<Step> {
            val usual = future(today, 1).firstOrNull() ?: return emptyList()
            val month = YearMonth.from(today)
            val end = monthEnd(today)
            val past = history(month)
            val incomes = entries.filter { it.row.type == FinanceType.INCOME }.groupBy { YearMonth.from(it.day) }
            val regular = past.count { incomes.containsKey(it) } * 2 > past.size
            fun income(target: YearMonth, afterDay: Int) = incomes[target].orEmpty().filter { it.day.dayOfMonth > afterDay }.sumOf { it.cents }
            val incomeRest = maxOf(median(past.map { income(it, today.dayOfMonth) }), income(month, today.dayOfMonth))
            val incomeMonth = median(past.map { income(it, 0) })

            var step = Step(month, end.expectedCents - end.spentCents, end.lowCents - end.spentCents, end.highCents - end.spentCents,
                if (regular) incomeRest else null)
            val out = mutableListOf(step)
            for (ahead in 1..count) {
                val target = month.plusMonths(ahead.toLong())
                // What is already written for that month is the minimum.
                val planned = days(target).sum()
                step = Step(target, step.expectedCents + maxOf(usual.expectedCents, planned), step.lowCents + maxOf(usual.lowCents, planned),
                    step.highCents + maxOf(usual.highCents, planned), step.incomeCents?.plus(maxOf(incomeMonth, income(target, 0))))
                out += step
            }
            return out
        }

        fun yearToDate(today: LocalDate): Long = expenses.filter { it.day.year == today.year && !it.day.isAfter(today) }.sumOf { it.cents }

        /** Spent so far, rest of this month, then one usual month for each month left. */
        fun yearEnd(today: LocalDate): Long? {
            val end = monthEnd(today)
            if (end.method == Method.NONE) return null
            val left = 12 - today.monthValue
            val usual = if (left == 0) 0L else future(today, 1).firstOrNull()?.expectedCents ?: return null
            return yearToDate(today) + (end.expectedCents - end.spentCents) + usual * left
        }

        /** Running total of [month] and of a usual month. The current month stops at [today]. */
        fun trend(month: YearMonth, today: LocalDate): Trend {
            val running = month == YearMonth.from(today)
            val current = days(month).let { if (running) it.take(today.dayOfMonth) else it }.runningTotal()
            val past = history(month)
            val usual = if (past.size < MIN_MONTHS_FOR_MONTH_END) emptyList() else {
                val curves = past.map { days(it).runningTotal() }
                (0 until month.lengthOfMonth()).map { index -> median(curves.map { it.getOrElse(index) { _ -> it.last() } }) }
            }
            return Trend(month, current, usual, if (running) monthEnd(today) else null)
        }

        /** Categories of this month against the same days of the usual month, largest first. */
        fun categories(today: LocalDate): List<CategoryTrend> {
            val month = YearMonth.from(today)
            fun until(target: YearMonth) = byMonth[target].orEmpty().filter { it.day.dayOfMonth <= today.dayOfMonth }
                .groupBy { it.row.category }.mapValues { (_, rows) -> rows.sumOf { it.cents } }
            val now = until(month)
            val past = history(month).map { until(it) }
            return (now.keys + past.flatMap { it.keys }).distinct().map { name ->
                CategoryTrend(name, now[name] ?: 0L, if (past.size < MIN_MONTHS_FOR_MONTH_END) 0L else median(past.map { it[name] ?: 0L }))
            }.filter { it.cents > 0 || it.usualCents > 0 }.sortedByDescending { maxOf(it.cents, it.usualCents) }
        }

        fun averageNet(today: LocalDate): Long? = history(YearMonth.from(today)).takeIf { it.size >= MIN_MONTHS_FOR_FUTURE }
            ?.map { total(it).netCents }?.let { it.sum() / it.size }

        fun largest(month: YearMonth): FinanceRecord? = byMonth[month]?.maxByOrNull { it.cents }?.row

        /** Day of the week with the highest average, counting also the weeks in which nothing was spent. */
        fun heaviestWeekday(today: LocalDate): Pair<DayOfWeek, Long>? {
            val past = history(YearMonth.from(today)).takeIf { it.size >= MIN_MONTHS_FOR_FUTURE } ?: return null
            val sums = LongArray(7)
            val counts = IntArray(7)
            past.forEach { month -> days(month).forEachIndexed { index, cents ->
                val slot = month.atDay(index + 1).dayOfWeek.value - 1
                sums[slot] += cents
                counts[slot]++
            } }
            val best = sums.indices.maxByOrNull { sums[it] / counts[it].coerceAtLeast(1) } ?: return null
            return DayOfWeek.of(best + 1) to sums[best] / counts[best].coerceAtLeast(1)
        }
    }

    private fun List<Long>.runningTotal(): List<Long> {
        var sum = 0L
        return map { sum += it; sum }
    }

    fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0L
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
    }

    /** What usually happened: with enough months the most unusual one on each side is left out. */
    private fun range(values: List<Long>): Pair<Long, Long> {
        val sorted = values.sorted()
        return if (sorted.size >= 5) sorted[1] to sorted[sorted.size - 2] else sorted.first() to sorted.last()
    }

    /** Round step for at most [lines] gridlines: 1, 2 or 5 times a power of ten. */
    fun gridStep(maxCents: Long, lines: Int): Long {
        if (maxCents <= 0) return 100L
        var unit = 100L
        while (true) {
            for (factor in longArrayOf(1, 2, 5)) if (unit * factor * lines >= maxCents) return unit * factor
            unit *= 10
        }
    }
}
