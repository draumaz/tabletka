package xyz.draumaz.tabletka.widget

import xyz.draumaz.tabletka.engine.PhaseWindow

/** Budget for the fixed header, padding, optional footer and rows. The graph gets the rest. */
internal class WidgetLayout(val width: Int, height: Int, entries: Int, fontScale: Float) {
    val showTime = width >= 240 * fontScale.coerceAtMost(1.5f)
    val showAmounts = width >= 250 * fontScale.coerceAtMost(1.5f)
    val footer = height >= 188
    val showNotice = width >= 220 * fontScale
    private val available = height - 58 - if (footer) 20 else 0
    val rows = minOf(entries, ((available - 52) / 26).coerceIn(0, 8))
    val more = entries - rows
    val graphWidth = (width - 24).coerceIn(100, 600)
    private val plotSpace = available - rows * 26
    val showAxis = plotSpace >= 84 && width >= 160 * fontScale
    val graphHeight = (plotSpace - if (showAxis) 20 else 0).coerceIn(44, 400)
}

/** Prefer phase changes over a five-minute refresh. The OS may defer non-waking alarms. */
internal fun nextWidgetRefresh(
    nowMs: Long, phases: List<PhaseWindow>, hasActive: Boolean, hasRecentDose: Boolean,
): Long? {
    if (!hasActive) return if (hasRecentDose) nowMs + 60_000L else null
    val next = phases.filter { it.endMs > nowMs }.minOfOrNull { it.endMs }
    return minOf(nowMs + 300_000L, next ?: Long.MAX_VALUE)
}
