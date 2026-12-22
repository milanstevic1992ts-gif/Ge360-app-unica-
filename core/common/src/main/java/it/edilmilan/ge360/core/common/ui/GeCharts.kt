package it.edilmilan.ge360.core.common.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/** Una barra: [share] da 0 a 1 rispetto alla piu' lunga, il valore e' scritto accanto. */
data class GeBar(val label: String, val share: Float, val value: String)

/** Barre orizzontali di una sola serie: nome a sinistra, valore a destra, mai solo il colore. */
fun Context.geBarList(rows: List<GeBar>): LinearLayout = LinearLayout(this).apply {
    Ge360Brand.sync(context)
    orientation = LinearLayout.VERTICAL
    rows.forEach { bar ->
        val share = if (bar.share.isFinite()) bar.share.coerceIn(0f, 1f) else 0f
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(context.geSignatureText(bar.label, GeType.BODY_SM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(context.geSignatureText(bar.value, GeType.BODY_SM, true),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }, geButtonParams(GeSpace.MD))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = brandRounded(Ge360Brand.Border, Ge360Brand.Border, GeSpace.XS, 0)
            addView(View(context).apply { background = brandRounded(Ge360Brand.Primary, Ge360Brand.Primary, GeSpace.XS, 0) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, share))
            addView(View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - share))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeSpace.SM)).apply { topMargin = dp(GeSpace.XS) })
    }
}

/**
 * Andamento su tre gradini con un nome (Contento, Tranquillo, Teso): niente numeri
 * da 0 a 100 che nessuno saprebbe leggere. [levels] dall'alto in basso; ogni punto
 * ha il gradino (2 in alto, 0 in basso) e la data.
 */
@SuppressLint("ViewConstructor")
class GeLevelChart(context: Context, private val levels: List<String>, private val points: List<Pair<Int, String>>) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        Ge360Brand.sync(context)
        contentDescription = points.joinToString(", ") { (level, on) -> on + ": " + levels[row(level)].lowercase() }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun row(level: Int) = (levels.lastIndex - level).coerceIn(0, levels.lastIndex)
    private fun textPx() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, GeType.CAPTION, resources.displayMetrics)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = context.dp(GeTouch.MINIMUM * 3) + textPx().toInt()
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dot = context.dp(GeSpace.XS + 1).toFloat()
        ink.textSize = textPx()
        val left = levels.maxOf { ink.measureText(it) } + context.dp(GeSpace.SM)
        val top = ink.textSize
        val bottom = height - ink.textSize * 2.2f
        fun y(level: Int) = top + (bottom - top) * row(level) / (levels.size - 1).coerceAtLeast(1)
        levels.forEachIndexed { index, name ->
            val at = y(levels.lastIndex - index)
            ink.style = Paint.Style.FILL
            ink.color = Ge360Brand.TextSecondary
            canvas.drawText(name, 0f, at + ink.textSize / 3, ink)
            ink.color = Ge360Brand.Border
            ink.strokeWidth = context.dp(GeSpace.XS) / 4f
            canvas.drawLine(left, at, width.toFloat(), at, ink)
        }
        if (points.isEmpty()) return
        // Le date sono centrate sotto i punti: mezza data di margine ai due lati.
        val half = points.maxOf { ink.measureText(it.second) } / 2
        val from = left + maxOf(half, dot)
        val to = width - maxOf(half, dot)
        fun x(index: Int) = if (points.size == 1) (from + to) / 2 else from + (to - from) * index / (points.size - 1)
        ink.color = Ge360Brand.Accent
        ink.strokeWidth = context.dp(GeSpace.XS) / 2f
        for (i in 1 until points.size) canvas.drawLine(x(i - 1), y(points[i - 1].first), x(i), y(points[i].first), ink)
        points.forEachIndexed { i, (level, on) ->
            ink.color = Ge360Brand.Accent
            canvas.drawCircle(x(i), y(level), dot, ink)
            ink.color = Ge360Brand.TextSecondary
            canvas.drawText(on, x(i) - ink.measureText(on) / 2, height - ink.textSize / 2, ink)
        }
    }
}
