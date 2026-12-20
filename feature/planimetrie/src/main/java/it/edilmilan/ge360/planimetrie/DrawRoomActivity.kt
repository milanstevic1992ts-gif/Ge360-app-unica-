package it.edilmilan.ge360.planimetrie

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import kotlin.math.abs

/**
 * Disegno a mano di un ambiente rettangolare: trascina da un angolo all'altro.
 * Restituisce lunghezza e larghezza in metri (arrotondate a 5 cm).
 */
class DrawRoomActivity : AppCompatActivity() {
    private lateinit var info: TextView
    private lateinit var use: View
    private lateinit var pad: DrawPad
    private var lengthM = 0.0
    private var widthM = 0.0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pad = DrawPad(this) { l, w ->
            lengthM = l
            widthM = w
            info.text = "Lunghezza ${fmt(l)} m × larghezza ${fmt(w)} m"
            use.isEnabled = l > 0.0 && w > 0.0
        }
        info = TextView(this).apply {
            textSize = GeType.H3
            setTextColor(Ge360Brand.Text)
            gravity = Gravity.CENTER
            text = "Trascina da un angolo all'altro. La griglia è larga 8 m, a quadri da 50 cm."
        }
        use = gePrimaryButton("Usa queste misure") {
            setResult(RESULT_OK, Intent()
                .putExtra("length", lengthM)
                .putExtra("width", widthM))
            finish()
        }.apply { isEnabled = false }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ge360Brand.Background)
            setPadding(dp(GeSpace.LG), dp(GeSpace.LG), dp(GeSpace.LG), dp(GeSpace.LG))
        }
        root.addView(TextView(this).apply {
            text = "Disegna la stanza"
            textSize = GeType.H2
            setTextColor(Ge360Brand.ForestDark)
        })
        root.addView(info, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.XS) })
        root.addView(pad, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(GeSpace.SM); bottomMargin = dp(GeSpace.SM) })
        root.addView(use, LinearLayout.LayoutParams(-1, dp(54)))
        root.addView(geSecondaryButton("Annulla") { finish() }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(GeSpace.XS) })
        setContentView(root)
    }

    private companion object {
        const val VISIBLE_M = 8f
    }

    private fun fmt(v: Double): String = String.format("%.2f", v).replace('.', ',')

    /** Griglia da 0,5 m; la larghezza dello schermo vale [VISIBLE_M] metri. */
    private class DrawPad(context: android.content.Context, private val onChange: (Double, Double) -> Unit) : View(context) {
        private var metre = context.resources.displayMetrics.density * 40f
        private var ax = 0f; private var ay = 0f; private var bx = 0f; private var by = 0f
        private var drawing = false
        private val grid = Paint().apply { color = 0x22000000; strokeWidth = 1f }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ge360Brand.Accent; style = Paint.Style.STROKE; strokeWidth = 6f }
        private val fill = Paint().apply { color = Ge360Brand.Accent; alpha = 60 }
        private val snap = 0.05

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { ax = e.x; ay = e.y; bx = e.x; by = e.y; drawing = true }
                MotionEvent.ACTION_MOVE -> if (drawing) { bx = e.x; by = e.y }
                MotionEvent.ACTION_UP -> if (drawing) { bx = e.x; by = e.y; drawing = false }
                else -> return false
            }
            val l = q(abs(bx - ax) / metre)
            val w = q(abs(by - ay) / metre)
            onChange(l, w)
            invalidate()
            return true
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0) metre = w / VISIBLE_M
        }

        private fun q(m: Float): Double = Math.round(m / snap.toFloat() * 1.0) * snap

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            var x = 0f
            while (x < width) { c.drawLine(x, 0f, x, height.toFloat(), grid); x += metre / 2 }
            var y = 0f
            while (y < height) { c.drawLine(0f, y, width.toFloat(), y, grid); y += metre / 2 }
            if (ax != bx || ay != by) {
                val l = minOf(ax, bx); val r = maxOf(ax, bx)
                val t = minOf(ay, by); val b = maxOf(ay, by)
                c.drawRect(l, t, r, b, fill)
                c.drawRect(l, t, r, b, edge)
            }
        }
    }
}
