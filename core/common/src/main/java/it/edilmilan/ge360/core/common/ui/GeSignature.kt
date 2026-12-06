package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** Signature components: one native visual vocabulary for operational screens. */
fun Context.geSignatureText(value: String, size: Float = GeType.BODY,
                            emphasized: Boolean = false): TextView = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(if (emphasized) Ge360Brand.Text else Ge360Brand.TextSecondary)
    if (emphasized) setTypeface(typeface, Typeface.BOLD)
}

fun Context.geCompactHeader(title: String, subtitle: String = "",
                            trailingLabel: String? = null, trailingAction: (() -> Unit)? = null): View =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(GeSpace.SM))
        addView(LinearLayout(this@geCompactHeader).apply {
            orientation = LinearLayout.VERTICAL
            addView(geSignatureText(title, GeType.TITLE, true))
            if (subtitle.isNotBlank()) addView(geSignatureText(subtitle, GeType.BODY_SM).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailingLabel != null && trailingAction != null) {
            addView(geSecondaryButton(trailingLabel, trailingAction).apply {
                minimumHeight = dp(GeTouch.MINIMUM)
                textSize = GeType.BODY
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(GeSpace.SM) })
        }
    }

/** Large, calm tiles for direct actions, not miniature dashboards. */
fun Context.geActionTile(title: String, detail: String, iconRes: Int? = null,
                         action: () -> Unit): MaterialCardView =
    MaterialCardView(this).apply {
        applyGe360Card(fill = Ge360Brand.Surface)
        isClickable = true
        isFocusable = true
        contentDescription = if (detail.isBlank()) title else "$title · $detail"
        setOnClickListener { action() }
        addView(LinearLayout(this@geActionTile).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minimumHeight = dp(96)
            setPadding(dp(GeSpace.MD), dp(GeSpace.MD), dp(GeSpace.MD), dp(GeSpace.MD))
            if (iconRes != null) addView(ImageView(this@geActionTile).apply {
                setImageResource(iconRes)
                setColorFilter(Ge360Brand.Accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { bottomMargin = dp(GeSpace.SM) })
            addView(geSignatureText(title, GeType.H3, true))
            if (detail.isNotBlank()) addView(geSignatureText(detail, GeType.BODY_SM))
        })
    }

/** Row with a readable name, calculation/context and amount. Overflow remains a distinct action. */
fun Context.geWorkRow(title: String, detail: String, amount: String, actionLabel: String,
                       actionDescription: String, onAction: (() -> Unit)?): View =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(GeSpace.XS), 0, dp(GeSpace.XS))
        addView(MaterialCardView(this@geWorkRow).apply {
            applyGe360Card()
            addView(LinearLayout(this@geWorkRow).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(GeSpace.MD), dp(GeSpace.MD), dp(GeSpace.SM), dp(GeSpace.MD))
                addView(LinearLayout(this@geWorkRow).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(geSignatureText(title, GeType.H3, true))
                    if (detail.isNotBlank()) addView(geSignatureText(detail, GeType.BODY_SM))
                    addView(geSignatureText(amount, GeType.H2, true).apply {
                        setPadding(0, dp(GeSpace.XS), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (onAction != null) addView(geSecondaryButton(actionLabel, onAction).apply {
                    contentDescription = actionDescription
                    isFocusable = false
                    minimumWidth = dp(GeTouch.MINIMUM)
                    minWidth = dp(GeTouch.MINIMUM)
                    minimumHeight = dp(GeTouch.MINIMUM)
                    setPadding(dp(GeSpace.XS), 0, dp(GeSpace.XS), 0)
                }, LinearLayout.LayoutParams(dp(GeTouch.COMFORTABLE), ViewGroup.LayoutParams.WRAP_CONTENT))
                else addView(geSignatureText(actionLabel, GeType.TITLE, true).apply {
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), ViewGroup.LayoutParams.WRAP_CONTENT))
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

/** Responsive grid: narrow screens and enlarged text use one column, no fixed card height. */
fun Context.geResponsiveTiles(tiles: List<View>): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val columns = if (resources.configuration.screenWidthDp >= 360 &&
        resources.configuration.fontScale <= 1.25f) 2 else 1
    tiles.chunked(columns).forEachIndexed { index, group ->
        addView(LinearLayout(this@geResponsiveTiles).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = columns.toFloat()
            group.forEachIndexed { position, tile ->
                addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (position > 0) marginStart = dp(GeSpace.SM)
                })
            }
            if (group.size < columns) addView(View(this@geResponsiveTiles),
                LinearLayout.LayoutParams(0, 1, (columns - group.size).toFloat()))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (index > 0) topMargin = dp(GeSpace.SM)
        })
    }
}
