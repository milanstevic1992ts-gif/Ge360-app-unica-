package it.edilmilan.ge360.spese

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Never alone at the start of a line. */
private const val EURO = "\u00A0€"

/** Whole euros: cents are noise in a chart and false precision in an estimate. */
internal fun wholeEuro(cents: Long): String = NumberFormat.getIntegerInstance(Locale.ITALY).format(Math.round(cents / 100.0)) + EURO

internal fun shortMonth(month: YearMonth): String =
    month.month.getDisplayName(TextStyle.SHORT, Locale.ITALY).trimEnd('.').replaceFirstChar { it.titlecase(Locale.ITALY) }

/** Chart colours, distinguishable also by who does not see red and green. Darker steps on the dark surface. */
internal object ChartInk {
    private val dark: Boolean get() = ColorUtils.calculateLuminance(Ge360Brand.Surface) < 0.3
    val company: Int get() = softened(Ge360Brand.Primary)
    val personal: Int get() = softened(Ge360Brand.TechnicalBlue)
    /** Large marks in the bright tones chosen for text would glare on the dark surface. */
    private fun softened(color: Int): Int = if (dark) ColorUtils.blendARGB(color, Ge360Brand.Background, 0.12f) else color
    fun faded(color: Int, alpha: Int): Int = ColorUtils.setAlphaComponent(color, alpha)
    /** One hue, from almost nothing to full: more colour, more money. */
    fun heat(share: Float): Int =
        if (share <= 0f) Ge360Brand.Background else ColorUtils.blendARGB(Ge360Brand.Surface, company, 0.18f + 0.82f * share.coerceAtMost(1f))
}

/** Common parts: text sizes that follow the phone settings, entry animation, choice with a tap or a slide. */
@SuppressLint("ViewConstructor")
internal abstract class ExpenseChart(context: Context, private val heightDp: Int) : View(context) {
    /** Receives the element touched. Without it the chart does not take touches and the card stays tappable. */
    var onPick: ((Int) -> Unit)? = null
        set(value) { field = value; isClickable = value != null }
    var picked = -1
        set(value) { if (field != value) { field = value; invalidate() } }

    protected var reveal = 1f
    private var animator: ValueAnimator? = null
    protected val density = resources.displayMetrics.density
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    protected val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val box = RectF()

    protected fun px(value: Float) = value * density
    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
    protected val lineHeight: Float get() = sp(GeType.CAPTION) * 1.4f

    fun animateIn() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 550
            interpolator = DecelerateInterpolator()
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        reveal = 1f
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Larger text needs more room, or the labels would cover the marks.
        val height = context.dp(heightDp) + (lineHeight - px(GeType.CAPTION * 1.4f)).coerceAtLeast(0f) * 2
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), resolveSize(height.toInt(), heightMeasureSpec))
    }

    protected fun label(canvas: Canvas, value: String, x: Float, y: Float, strong: Boolean = false,
                        align: Paint.Align = Paint.Align.LEFT, color: Int = if (strong) Ge360Brand.Text else Ge360Brand.TextSecondary) {
        text.textSize = sp(GeType.CAPTION)
        text.typeface = if (strong) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.color = color
        val width = text.measureText(value)
        val left = when (align) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - width / 2; else -> x - width }
        canvas.drawText(value, left.coerceIn(0f, (this.width - width).coerceAtLeast(0f)), y, text)
    }

    protected fun textWidth(value: String, strong: Boolean = false): Float {
        text.textSize = sp(GeType.CAPTION)
        text.typeface = if (strong) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        return text.measureText(value)
    }

    protected fun hairline(canvas: Canvas, y: Float, color: Int = Ge360Brand.Border, from: Float = 0f) {
        stroke.pathEffect = null
        stroke.strokeWidth = px(1f)
        stroke.color = color
        canvas.drawLine(from, y, width.toFloat(), y, stroke)
    }

    /** Column from the baseline: rounded only at the end that carries the value. */
    protected fun column(canvas: Canvas, left: Float, right: Float, base: Float, end: Float, color: Int, roundEnd: Boolean = true) {
        if (Math.abs(end - base) < 0.5f) return
        val r = if (roundEnd) minOf(px(4f), Math.abs(end - base), (right - left) / 2) else 0f
        box.set(left, minOf(base, end), right, maxOf(base, end))
        shape.reset()
        shape.addRoundRect(box, if (end < base) floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) else floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r), Path.Direction.CW)
        fill.color = color
        canvas.drawPath(shape, fill)
    }

    protected abstract fun pickAt(x: Float, y: Float): Int

    private fun pick(event: MotionEvent) {
        val index = pickAt(event.x, event.y)
        if (index >= 0 && index != picked) { picked = index; onPick?.invoke(index) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onPick == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> pick(event)
            MotionEvent.ACTION_UP -> performClick()
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Running total of the month, the usual month behind it and the estimate until the last day. */
@SuppressLint("ViewConstructor")
internal class MonthTrendChart(context: Context, private val trend: ExpenseForecast.Trend, heightDp: Int = 190) : ExpenseChart(context, heightDp) {
    private val days = trend.month.lengthOfMonth()
    private val line = Path()
    private val end = trend.end?.takeIf { it.method != ExpenseForecast.Method.NONE && trend.current.size < days }
    private val peak = maxOf(trend.current.lastOrNull() ?: 0L, trend.usual.lastOrNull() ?: 0L, end?.highCents ?: 0L).coerceAtLeast(100L)

    init {
        contentDescription = buildString {
            append("Andamento delle uscite. Speso ${wholeEuro(trend.current.lastOrNull() ?: 0L)}.")
            end?.let { append(" Stima a fine mese ${wholeEuro(it.expectedCents)}.") }
            trend.usual.lastOrNull()?.let { append(" Un mese normale chiude a ${wholeEuro(it)}.") }
        }
    }

    private val firstX get() = px(4f)
    private val lastX get() = width - px(8f)
    private val base get() = height - lineHeight - px(4f)
    private fun x(index: Int) = firstX + (lastX - firstX) * index / (days - 1)
    private fun y(cents: Long) = base - (base - lineHeight * 1.3f) * cents / peak

    override fun pickAt(x: Float, y: Float): Int =
        Math.round((x - firstX) / ((lastX - firstX) / (days - 1))).coerceIn(0, days - 1)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val step = ExpenseForecast.gridStep(peak, 3)
        var grid = step
        while (grid <= peak) {
            hairline(canvas, y(grid))
            label(canvas, wholeEuro(grid), 0f, y(grid) - px(3f))
            grid += step
        }
        hairline(canvas, base, Ge360Brand.BorderStrong)
        listOf(1, 10, 20, days).forEach { label(canvas, it.toString(), x(it - 1), height - px(3f), align = Paint.Align.CENTER) }

        if (trend.usual.isNotEmpty()) curve(canvas, trend.usual, Ge360Brand.TextSecondary, 1.5f, trend.usual.size)
        if (trend.current.isEmpty()) return
        val shown = (1 + (trend.current.size - 1) * reveal).toInt().coerceIn(1, trend.current.size)
        path(trend.current, shown)
        line.lineTo(x(shown - 1), base)
        line.lineTo(x(0), base)
        line.close()
        fill.color = ChartInk.faded(ChartInk.company, 30)
        canvas.drawPath(line, fill)

        val last = trend.current.size - 1
        if (end != null && reveal == 1f) {
            line.reset()
            line.moveTo(x(last), y(trend.current[last]))
            line.lineTo(x(days - 1), y(end.highCents))
            line.lineTo(x(days - 1), y(end.lowCents))
            line.close()
            fill.color = ChartInk.faded(ChartInk.company, 46)
            canvas.drawPath(line, fill)
            line.reset()
            line.moveTo(x(last), y(trend.current[last]))
            line.lineTo(x(days - 1), y(end.expectedCents))
            stroke.color = ChartInk.company
            stroke.strokeWidth = px(2f)
            stroke.pathEffect = DashPathEffect(floatArrayOf(px(5f), px(5f)), 0f)
            canvas.drawPath(line, stroke)
            stroke.pathEffect = null
            dot(canvas, x(days - 1), y(end.expectedCents), Ge360Brand.Surface, ChartInk.company)
        }
        curve(canvas, trend.current, ChartInk.company, 2.5f, shown)
        dot(canvas, x(shown - 1), y(trend.current[shown - 1]), ChartInk.company, Ge360Brand.Surface)

        if (picked in 0 until days) {
            stroke.color = Ge360Brand.TextSecondary
            stroke.strokeWidth = px(1f)
            canvas.drawLine(x(picked), lineHeight, x(picked), base, stroke)
            if (picked <= last) dot(canvas, x(picked), y(trend.current[picked]), ChartInk.company, Ge360Brand.Surface)
        }
        if (end != null && reveal == 1f) {
            // Above the estimate, unless the band reaches the top of the chart.
            label(canvas, "≈ " + wholeEuro(end.expectedCents), lastX, (y(end.highCents) - px(7f)).coerceAtLeast(lineHeight), true, Paint.Align.RIGHT)
        }
    }

    private fun path(values: List<Long>, count: Int) {
        line.reset()
        for (index in 0 until count) if (index == 0) line.moveTo(x(0), y(values[0])) else line.lineTo(x(index), y(values[index]))
    }

    private fun curve(canvas: Canvas, values: List<Long>, color: Int, widthDp: Float, count: Int) {
        path(values, count)
        stroke.pathEffect = null
        stroke.color = color
        stroke.strokeWidth = px(widthDp)
        canvas.drawPath(line, stroke)
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, inside: Int, ring: Int) {
        fill.color = ring
        canvas.drawCircle(x, y, px(6.5f), fill)
        fill.color = inside
        canvas.drawCircle(x, y, px(4.5f), fill)
    }
}

/** From today forward: how much will have gone out, and come in, by the end of each month. */
@SuppressLint("ViewConstructor")
internal class ProjectionChart(context: Context, private val steps: List<ExpenseForecast.Step>) : ExpenseChart(context, 210) {
    private val peak = maxOf(steps.last().highCents, steps.last().incomeCents ?: 0L).coerceAtLeast(100L)
    private val step = ExpenseForecast.gridStep(peak, 5)
    private val line = Path()
    private val gutter get() = textWidth(wholeEuro(peak / step * step)) + px(6f)
    private val base get() = height - lineHeight - px(4f)

    init { contentDescription = "Proiezione fino a ${shortMonth(steps.last().month)} ${steps.last().month.year}: uscite circa ${wholeEuro(steps.last().expectedCents)}." }

    /** Point 0 is today, with nothing spent yet; point 1 is the end of this month. */
    private fun x(point: Int) = gutter + px(2f) + (width - gutter - px(10f)) * point / steps.size
    private fun y(cents: Long) = base - (base - px(10f)) * cents / peak * reveal
    private fun at(point: Int, value: (ExpenseForecast.Step) -> Long) = y(if (point == 0) 0L else value(steps[point - 1]))

    override fun pickAt(x: Float, y: Float): Int =
        (Math.round((x - gutter) / ((width - gutter - px(10f)) / steps.size)) - 1).coerceIn(0, steps.size - 1)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val start = gutter
        if (width < start + px(40f)) return
        var grid = step
        while (grid <= peak) {
            val level = base - (base - px(10f)) * grid / peak
            hairline(canvas, level, from = start)
            label(canvas, wholeEuro(grid), start - px(6f), level + lineHeight * 0.27f, align = Paint.Align.RIGHT)
            grid += step
        }
        hairline(canvas, base, Ge360Brand.BorderStrong, start)

        line.reset()
        line.moveTo(x(0), at(0) { it.highCents })
        for (point in 1..steps.size) line.lineTo(x(point), at(point) { it.highCents })
        for (point in steps.size downTo 0) line.lineTo(x(point), at(point) { it.lowCents })
        line.close()
        fill.color = ChartInk.faded(ChartInk.company, 46)
        canvas.drawPath(line, fill)

        if (picked in steps.indices) {
            stroke.pathEffect = null
            stroke.color = Ge360Brand.TextSecondary
            stroke.strokeWidth = px(1f)
            canvas.drawLine(x(picked + 1), px(4f), x(picked + 1), base, stroke)
        }
        if (steps.last().incomeCents != null) series(canvas, Ge360Brand.Text) { it.incomeCents ?: 0L }
        series(canvas, ChartInk.company) { it.expectedCents }

        // The last month is always named; the others only where there is room.
        val every = generateSequence(1) { it + 1 }.first { (x(1) - x(0)) * it > textWidth("Mmm") + px(8f) }
        for (point in 1..steps.size) if ((steps.size - point) % every == 0 && x(point) > x(0) + textWidth("Oggi"))
            label(canvas, shortMonth(steps[point - 1].month), x(point), height - px(3f), point - 1 == picked, Paint.Align.CENTER)
        label(canvas, "Oggi", x(0), height - px(3f), align = Paint.Align.CENTER)
    }

    private fun series(canvas: Canvas, color: Int, value: (ExpenseForecast.Step) -> Long) {
        line.reset()
        line.moveTo(x(0), at(0, value))
        for (point in 1..steps.size) line.lineTo(x(point), at(point, value))
        stroke.color = color
        stroke.strokeWidth = px(2.5f)
        // Dashed like every estimate in these screens.
        stroke.pathEffect = DashPathEffect(floatArrayOf(px(6f), px(5f)), 0f)
        canvas.drawPath(line, stroke)
        stroke.pathEffect = null
        for (point in 1..steps.size) {
            val chosen = point - 1 == picked
            // With many months the dots would hide the line.
            if (!chosen && steps.size > 8) continue
            fill.color = Ge360Brand.Surface
            canvas.drawCircle(x(point), at(point, value), px(if (chosen) 7f else 5f), fill)
            fill.color = color
            canvas.drawCircle(x(point), at(point, value), px(if (chosen) 5f else 3f), fill)
        }
    }
}

/** Last months with company and personal stacked, then the estimated months in lighter outlined columns. */
@SuppressLint("ViewConstructor")
internal class MonthsChart(context: Context, private val months: List<ExpenseForecast.MonthTotal>, private val future: List<ExpenseForecast.Future>,
                           private val usualCents: Long?) : ExpenseChart(context, 200) {
    private val count = months.size + future.size
    private val peak = maxOf(months.maxOfOrNull { it.expenseCents } ?: 0L, future.maxOfOrNull { it.expectedCents } ?: 0L, usualCents ?: 0L).coerceAtLeast(100L)
    private val outline = RectF()
    private val step = ExpenseForecast.gridStep(peak, 3)
    /** Room for the amounts, so that no column and no line passes over them. */
    private val gutter get() = textWidth(wholeEuro(peak / step * step)) + px(6f)
    private val slot get() = (width - gutter) / count
    private val base get() = height - lineHeight - px(4f)
    private fun y(cents: Long) = base - (base - lineHeight * 1.5f) * cents / peak

    init { contentDescription = "Uscite degli ultimi ${months.size} mesi" + if (future.isEmpty()) "." else " e stima dei prossimi ${future.size}." }

    override fun pickAt(x: Float, y: Float): Int = ((x - gutter) / slot).toInt().coerceIn(0, count - 1)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val start = gutter
        val slot = this.slot
        var grid = step
        while (grid <= peak) {
            hairline(canvas, y(grid), from = start)
            label(canvas, wholeEuro(grid), start - px(6f), y(grid) + lineHeight * 0.27f, align = Paint.Align.RIGHT)
            grid += step
        }
        hairline(canvas, base, Ge360Brand.BorderStrong, start)
        val bar = minOf(slot * 0.66f, px(24f))
        // Every other month is named when there is no room for all of them.
        val everyMonth = (count - 1 downTo 0).all { textWidth(name(it)) + px(3f) < slot }
        for (index in 0 until count) {
            val left = start + slot * index + (slot - bar) / 2
            if (index == picked) {
                fill.color = Ge360Brand.Background
                canvas.drawRect(start + slot * index, 0f, start + slot * (index + 1), base, fill)
            }
            if (index < months.size) {
                val month = months[index]
                val split = y((month.businessCents * reveal).toLong())
                val end = y((month.expenseCents * reveal).toLong())
                column(canvas, left, left + bar, base, split, ChartInk.company, month.personalCents == 0L)
                if (month.personalCents > 0) {
                    val from = if (month.businessCents > 0) minOf(split - px(2f), base) else base
                    if (end < from) column(canvas, left, left + bar, from, end, ChartInk.personal)
                }
            } else {
                val end = y((future[index - months.size].expectedCents * reveal).toLong())
                column(canvas, left, left + bar, base, end, ChartInk.faded(Ge360Brand.TextSecondary, 50))
                outline.set(left, end, left + bar, base)
                stroke.color = Ge360Brand.TextSecondary
                stroke.strokeWidth = px(1f)
                stroke.pathEffect = DashPathEffect(floatArrayOf(px(3f), px(3f)), 0f)
                canvas.drawRoundRect(outline, px(4f), px(4f), stroke)
                stroke.pathEffect = null
            }
            if (everyMonth || (months.size - 1 - index) % 2 == 0)
                label(canvas, name(index), start + slot * index + slot / 2, height - px(3f), index == months.size - 1, Paint.Align.CENTER)
        }
        usualCents?.let {
            stroke.color = Ge360Brand.TextSecondary
            stroke.strokeWidth = px(1.5f)
            stroke.pathEffect = DashPathEffect(floatArrayOf(px(6f), px(4f)), 0f)
            canvas.drawLine(start, y(it), width.toFloat(), y(it), stroke)
            stroke.pathEffect = null
        }
    }

    private fun name(index: Int): String = shortMonth(if (index < months.size) months[index].month else future[index - months.size].month)
}

/** The days of a month as in a calendar, Monday first: where the money went out. */
@SuppressLint("ViewConstructor")
internal class DaysChart(context: Context, private val month: YearMonth, private val days: List<Long>, private val today: Int?) :
    ExpenseChart(context, 0) {
    private val offset = month.atDay(1).dayOfWeek.value - 1
    private val weeks = (offset + days.size + 6) / 7
    private val cell = RectF()
    /** The second largest day sets the scale when one day is far above: the others must stay readable. */
    private val scale = days.sortedDescending().let { sorted ->
        val first = sorted.firstOrNull() ?: 0L
        val second = sorted.getOrNull(1) ?: 0L
        if (second > 0 && first > second * 3) second * 3 else first
    }.coerceAtLeast(1L)
    private val columnWidth get() = width / 7f
    private val rowHeight get() = px(38f)

    init { contentDescription = "Giorni con spese: ${days.count { it > 0 }} su ${days.size}." }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), (lineHeight + px(4f) + rowHeight * weeks).toInt())

    override fun pickAt(x: Float, y: Float): Int {
        val row = ((y - lineHeight - px(4f)) / rowHeight).toInt()
        val index = row * 7 + (x / columnWidth).toInt().coerceIn(0, 6) - offset
        return if (y > lineHeight && index in days.indices) index else -1
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        listOf("L", "M", "M", "G", "V", "S", "D").forEachIndexed { index, name ->
            label(canvas, name, columnWidth * (index + 0.5f), lineHeight - px(3f), align = Paint.Align.CENTER)
        }
        days.forEachIndexed { index, cents ->
            val slot = offset + index
            val left = columnWidth * (slot % 7)
            val top = lineHeight + px(4f) + rowHeight * (slot / 7)
            cell.set(left + px(1f), top + px(1f), left + columnWidth - px(1f), top + rowHeight - px(1f))
            val share = cents.toFloat() / scale * reveal
            val color = ChartInk.heat(share)
            fill.color = color
            canvas.drawRoundRect(cell, px(6f), px(6f), fill)
            if (index == picked || index + 1 == today) {
                stroke.color = if (index == picked) Ge360Brand.Text else Ge360Brand.TextSecondary
                stroke.strokeWidth = px(if (index == picked) 2f else 1f)
                canvas.drawRoundRect(cell, px(6f), px(6f), stroke)
            }
            // Dark or light number, whichever reads better on the colour of the day.
            val ink = listOf(Ge360Brand.Text, Ge360Brand.OnInverse).maxByOrNull { ColorUtils.calculateContrast(it, color) } ?: Ge360Brand.Text
            label(canvas, (index + 1).toString(), cell.centerX(), cell.centerY() + lineHeight * 0.27f, cents > 0, Paint.Align.CENTER, ink)
        }
    }
}

/** What was left each month: above the line more came in, below more went out. */
@SuppressLint("ViewConstructor")
internal class BalanceChart(context: Context, private val months: List<ExpenseForecast.MonthTotal>) : ExpenseChart(context, 180) {
    private val high = maxOf(months.maxOfOrNull { it.netCents } ?: 0L, 0L)
    private val low = minOf(months.minOfOrNull { it.netCents } ?: 0L, 0L)
    private val span = (high - low).coerceAtLeast(100L)
    private val slot get() = width.toFloat() / months.size
    private fun y(cents: Long) = lineHeight * 1.3f + (height - lineHeight * 3.8f) * (high - cents) / span

    init { contentDescription = "Differenza tra entrate e uscite, ultimi ${months.size} mesi." }

    override fun pickAt(x: Float, y: Float): Int = (x / slot).toInt().coerceIn(0, months.size - 1)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bar = minOf(slot * 0.6f, px(24f))
        months.forEachIndexed { index, month ->
            val left = slot * index + (slot - bar) / 2
            if (index == picked) {
                fill.color = Ge360Brand.Background
                canvas.drawRect(slot * index, 0f, slot * (index + 1), height - lineHeight, fill)
            }
            val end = y((month.netCents * reveal).toLong())
            column(canvas, left, left + bar, y(0), end, if (month.netCents >= 0) Ge360Brand.Success else Ge360Brand.Danger)
            val value = wholeEuro(month.netCents).removeSuffix(EURO)
            if (textWidth(value) + px(2f) < slot)
                label(canvas, value, left + bar / 2, if (month.netCents >= 0) end - px(4f) else end + lineHeight * 0.9f, align = Paint.Align.CENTER)
            label(canvas, shortMonth(month.month), left + bar / 2, height - px(3f), index == months.size - 1, Paint.Align.CENTER)
        }
        hairline(canvas, y(0), Ge360Brand.BorderStrong)
    }
}

/** One category: the column is this month, the mark is a usual month at the same day. */
@SuppressLint("ViewConstructor")
internal class UsualBar(context: Context, private val cents: Long, private val usualCents: Long, private val topCents: Long) : ExpenseChart(context, 0) {
    private val bar = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun pickAt(x: Float, y: Float): Int = -1

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), context.dp(18))

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = width / topCents.coerceAtLeast(1L).toFloat()
        bar.set(0f, px(4f), width.toFloat(), height - px(4f))
        fill.color = Ge360Brand.Background
        canvas.drawRoundRect(bar, px(4f), px(4f), fill)
        bar.right = cents * scale * reveal
        fill.color = ChartInk.company
        if (cents > 0) canvas.drawRoundRect(bar, px(4f), px(4f), fill)
        if (usualCents > 0) {
            val x = (usualCents * scale).coerceIn(px(2f), width - px(2f))
            stroke.pathEffect = null
            stroke.color = Ge360Brand.Surface
            stroke.strokeWidth = px(5f)
            canvas.drawLine(x, px(1.5f), x, height - px(1.5f), stroke)
            stroke.color = Ge360Brand.Text
            stroke.strokeWidth = px(2f)
            canvas.drawLine(x, px(1.5f), x, height - px(1.5f), stroke)
        }
    }
}
