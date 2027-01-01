package xyz.draumaz.tabletka.design

import java.util.UUID
import kotlin.math.roundToInt

/** The plot, its event markers and the time labels share a left-to-right scale. */
internal fun chartX(timeMs: Long, startMs: Long, endMs: Long, widthPx: Float): Float {
    val span = (endMs - startMs).coerceAtLeast(1L)
    return ((timeMs - startMs).toDouble() / span).coerceIn(0.0, 1.0).toFloat() * widthPx
}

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

/** A visit owns its scroll and input state until it is popped, even for repeated routes. */
internal class DetailPage<T : Any>(val screen: T, val parent: DetailPage<T>? = null) {
    val stateKey = UUID.randomUUID().toString()
    val depth: Int = (parent?.depth ?: 0) + 1
}

/** Physical sign of incoming travel. Popping a nested detail also travels backward. */
internal fun pageDirection(from: Int, to: Int, fromDepth: Int, toDepth: Int, rtl: Boolean): Int {
    val forward = if (fromDepth == 0 && toDepth == 0) to > from else toDepth >= fromDepth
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
