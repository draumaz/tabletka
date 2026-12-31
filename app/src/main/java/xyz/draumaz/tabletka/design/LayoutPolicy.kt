package xyz.draumaz.tabletka.design

import kotlin.math.roundToInt

// Units are dp, relative to the safe content area. First is measured from layout start.
internal data class Fold(val from: Float, val to: Float, val horizontal: Boolean)
internal data class Split(val first: Float, val gap: Float, val stacked: Boolean)

internal fun splitFor(width: Float, height: Float, fold: Fold? = null): Split? {
    if (fold != null) {
        val extent = if (fold.horizontal) height else width
        val min = if (fold.horizontal) 240 else 280
        val gap = maxOf(32f, fold.to - fold.from)
        val first = (fold.from + fold.to - gap) / 2
        return if (first >= min && extent - first - gap >= min) Split(first, gap, fold.horizontal) else null
    }
    if (width < 840 || height < 480) return null
    return Split(width / 2, 0f, false)
}

/** Physical sign of incoming travel. Detail replacements push, returning to a tab pops. */
internal fun pageDirection(from: Int, to: Int, fromDetail: Boolean, toDetail: Boolean, rtl: Boolean): Int {
    val forward = toDetail || (!fromDetail && to > from)
    return if (forward != rtl) 1 else -1
}

/** Pixel budget left for the label after reserving all remaining icons and gaps. */
internal fun tabExtraWidth(
    available: Int, base: Int, gap: Int, following: Int, labelSpace: Int, expansion: Float,
): Int {
    val budget = available - base - following * (base + gap)
    return (labelSpace * expansion).roundToInt().coerceIn(0, budget.coerceAtLeast(0))
}

/** Null hands Back to Android, including the launcher's predictive animation. */
internal fun backDestination(active: String, home: String, hasDetail: Boolean, handleHome: Boolean): String? =
    when {
        hasDetail -> active
        handleHome && active != home -> home
        else -> null
    }
