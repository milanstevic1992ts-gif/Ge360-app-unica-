package it.edilmilan.ge360.core.common.ui

/** Pure layout and motion decisions; no runtime configuration cache. */
object GeVisualPolicy {
    fun stackedHeader(widthDp: Int, fontScale: Float): Boolean = widthDp < 360 || fontScale > 1.25f
    fun tileColumns(widthDp: Int, fontScale: Float): Int = if (stackedHeader(widthDp, fontScale)) 1 else 2
    fun stackActions(widthDp: Int, fontScale: Float, actionCount: Int): Boolean {
        if (actionCount <= 1) return false
        val usable = (widthDp - 2 * GeSpace.LG).coerceAtLeast(0)
        val required = actionCount.toDouble() * 128 * fontScale.coerceAtLeast(1f) +
            (actionCount - 1).toDouble() * GeSpace.SM
        return fontScale > 1.25f || required > usable
    }
    fun navigationTabWidth(fontScale: Float): Int =
        kotlin.math.ceil(64 * fontScale.coerceAtLeast(1f).toDouble()).toInt()

    fun navigationNeedsScroll(widthDp: Int, fontScale: Float, tabs: Int): Boolean =
        tabs > 0 && widthDp - 2 * GeSpace.SM < tabs * (navigationTabWidth(fontScale) + 4)

    fun navigationHeight(fontScale: Float): Int = when {
        fontScale >= 1.75f -> 108
        fontScale > 1.25f -> 92
        else -> 72
    }
    fun animateNavigation(userInitiated: Boolean, systemEnabled: Boolean): Boolean =
        userInitiated && systemEnabled
}
