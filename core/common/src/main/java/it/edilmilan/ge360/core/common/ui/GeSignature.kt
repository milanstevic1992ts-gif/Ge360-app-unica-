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
    Ge360Brand.sync(context)
    text = value
    textSize = size
    setTextColor(if (emphasized) Ge360Brand.Text else Ge360Brand.TextSecondary)
    if (emphasized) setTypeface(typeface, Typeface.BOLD)
}

fun Context.geCompactHeader(title: String, subtitle: String = "",
                            trailingLabel: String? = null, trailingAction: (() -> Unit)? = null): View =
    LinearLayout(this).apply {
        val stacked = GeVisualPolicy.stackedHeader(resources.configuration.screenWidthDp, resources.configuration.fontScale)
        orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = if (stacked) Gravity.START else Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(GeSpace.SM))
        addView(LinearLayout(this@geCompactHeader).apply {
            orientation = LinearLayout.VERTICAL
            addView(geSignatureText(title, GeType.TITLE, true))
            if (subtitle.isNotBlank()) addView(geSignatureText(subtitle, GeType.BODY_SM).apply {
                if (!stacked) {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
            })
        }, if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
        if (trailingLabel != null && trailingAction != null) {
            addView(geSecondaryButton(trailingLabel, trailingAction).apply {
                minimumHeight = dp(GeTouch.MINIMUM)
                textSize = GeType.BODY
            }, LinearLayout.LayoutParams(if (stacked) -1 else -2, -2).apply {
                if (stacked) topMargin = dp(GeSpace.XS) else marginStart = dp(GeSpace.SM)
            })
        }
    }

/** Large, calm tiles for direct actions, not miniature dashboards. */
fun Context.geActionTile(title: String, detail: String, iconRes: Int? = null,
                         iconFill: Int = Ge360Brand.PrimarySoft, action: () -> Unit): MaterialCardView =
    MaterialCardView(this).apply {
        // Figma GE/QuickAction: angoli 16, icona in un quadrato tenue 36, titolo 16 medio, sottotitolo 12.
        applyGe360Card(fill = Ge360Brand.Surface, radiusDp = GeRadius.CARD - 2)
        isClickable = true
        isFocusable = true
        contentDescription = if (detail.isBlank()) title else "$title · $detail"
        // Announce the actionable tile once, not its decorative text children.
        setOnClickListener { action() }
        addView(LinearLayout(this@geActionTile).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            minimumHeight = dp(GeTouch.COMFORTABLE * 2)
            setPadding(dp(GeSpace.LG), dp(GeSpace.MD + 2), dp(GeSpace.LG), dp(GeSpace.MD + 2))
            if (iconRes != null) addView(android.widget.FrameLayout(this@geActionTile).apply {
                background = brandRounded(iconFill, iconFill, GeRadius.SMALL, 0)
                addView(ImageView(this@geActionTile).apply {
                    setImageResource(iconRes)
                    setColorFilter(Ge360Brand.Forest)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, android.widget.FrameLayout.LayoutParams(dp(GeSpace.XL), dp(GeSpace.XL), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(GeSpace.XXL + GeSpace.SM), dp(GeSpace.XXL + GeSpace.SM)).apply {
                bottomMargin = dp(GeSpace.SM)
            })
            addView(TextView(this@geActionTile).apply {
                text = title
                textSize = GeType.H3
                setTextColor(Ge360Brand.Text)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            if (detail.isNotBlank()) addView(TextView(this@geActionTile).apply {
                text = detail
                textSize = GeType.CAPTION
                setTextColor(Ge360Brand.TextSecondary)
            })
        })
    }

/** Row with a readable name, calculation/context and amount. Overflow remains a distinct action. */
fun Context.geWorkRow(title: String, detail: String, amount: String, actionLabel: String,
                       actionDescription: String,
                       /** Facoltativo, a sinistra: per esempio il pallino della temperatura. */
                       leading: View? = null, onAction: (() -> Unit)?): View =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(GeSpace.XS), 0, dp(GeSpace.XS))
        addView(MaterialCardView(this@geWorkRow).apply {
            applyGe360Card()
            addView(LinearLayout(this@geWorkRow).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(if (leading == null) dp(GeSpace.MD) else 0, dp(GeSpace.MD), dp(GeSpace.SM), dp(GeSpace.MD))
                if (leading != null) addView(leading, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)))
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
    val columns = GeVisualPolicy.tileColumns(resources.configuration.screenWidthDp, resources.configuration.fontScale)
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
