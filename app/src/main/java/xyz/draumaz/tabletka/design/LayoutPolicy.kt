package xyz.draumaz.tabletka.design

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
