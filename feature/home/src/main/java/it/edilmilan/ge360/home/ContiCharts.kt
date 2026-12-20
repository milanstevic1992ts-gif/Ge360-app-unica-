package it.edilmilan.ge360.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import it.edilmilan.ge360.core.common.ui.Ge360Brand

/** Barre entrate/uscite per mese; i mesi di previsione sono più chiari. */
class MonthBarsView(context: Context) : View(context) {
    var months: List<ContiEngine.Month> = emptyList()
        set(value) { field = value; contentDescription = value.joinToString("; ") {
            "${label(it)}${if (it.forecast) " previsto" else ""}: entrate ${ContiEngine.money(it.income)}, uscite ${ContiEngine.money(it.expense)}"
        }; invalidate() }

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val axis = Paint().apply { strokeWidth = 2f }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun label(m: ContiEngine.Month) = MONTHS[m.month.monthValue - 1]

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(170f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (months.isEmpty()) return
        val labelH = dp(20f)
        val top = dp(6f)
        val chartH = height - labelH - top
        val max = months.maxOf { maxOf(it.income, it.expense) }.coerceAtLeast(1.0)
        val slot = width.toFloat() / months.size
        val barW = (slot * 0.32f).coerceAtMost(dp(14f))
        text.textSize = dp(11f)
        axis.color = Ge360Brand.Border
        canvas.drawLine(0f, top + chartH, width.toFloat(), top + chartH, axis)
        months.forEachIndexed { i, m ->
            val cx = slot * i + slot / 2
            fun draw(value: Double, left: Float, color: Int, soft: Int) {
                val h = (value / max * (chartH - dp(2f))).toFloat()
                bar.color = if (m.forecast) soft else color
                canvas.drawRoundRect(left, top + chartH - h, left + barW, top + chartH, dp(3f), dp(3f), bar)
            }
            draw(m.income, cx - barW - dp(1f), Ge360Brand.Success, Ge360Brand.SuccessSoft)
            draw(m.expense, cx + dp(1f), Ge360Brand.Accent, Ge360Brand.WarningSoft)
            text.color = if (m.forecast) Ge360Brand.PrimaryDark else Ge360Brand.TextSecondary
            canvas.drawText(label(m), cx, height - dp(5f), text)
        }
    }

    private companion object {
        val MONTHS = listOf("Gen", "Feb", "Mar", "Apr", "Mag", "Giu", "Lug", "Ago", "Set", "Ott", "Nov", "Dic")
    }
}

/** Linea della cassa prevista: il punto più basso è rosso, lo zero tratteggiato. */
class CashLineView(context: Context) : View(context) {
    var points: List<ContiEngine.CashPoint> = emptyList()
        set(value) { field = value; contentDescription = "Cassa prevista: " + value.joinToString("; ") {
            "tra ${it.day} giorni ${ContiEngine.money(it.balance)}"
        }; invalidate() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zero = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 10f), 0f)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(150f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (points.size < 2) return
        val pad = dp(10f)
        val bottomText = dp(18f)
        val lo = minOf(0.0, points.minOf { it.balance })
        val hi = maxOf(1.0, points.maxOf { it.balance })
        val maxDay = points.maxOf { it.day }.coerceAtLeast(1)
        fun x(day: Int) = pad + (width - 2 * pad) * day / maxDay.toFloat()
        fun y(v: Double) = (pad + (height - pad - bottomText - pad) * (1 - (v - lo) / (hi - lo))).toFloat()
        zero.color = Ge360Brand.Border
        zero.strokeWidth = dp(1f)
        canvas.drawLine(pad, y(0.0), width - pad, y(0.0), zero)
        line.color = Ge360Brand.Text
        line.strokeWidth = dp(3f)
        val path = Path()
        points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.day), y(p.balance)) else path.lineTo(x(p.day), y(p.balance)) }
        canvas.drawPath(path, line)
        val low = points.minByOrNull { it.balance }
        points.forEach { p ->
            dot.color = if (p == low) Ge360Brand.Danger else Ge360Brand.Text
            canvas.drawCircle(x(p.day), y(p.balance), dp(4.5f), dot)
        }
        text.color = Ge360Brand.TextSecondary
        text.textSize = dp(11f)
        text.textAlign = Paint.Align.LEFT
        canvas.drawText("oggi", pad, height - dp(4f), text)
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText("tra $maxDay giorni", width - pad, height - dp(4f), text)
    }
}
