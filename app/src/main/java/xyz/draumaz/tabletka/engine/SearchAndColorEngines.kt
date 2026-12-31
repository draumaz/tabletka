package xyz.draumaz.tabletka.engine

import xyz.draumaz.tabletka.domain.LibraryMode
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.SubstanceSummary
import kotlin.math.abs
import kotlin.math.min

/**
 * Ranked cascade search: exact -> alias exact -> prefix -> alias prefix -> contains -> fuzzy (Levenshtein <= 2).
 */
object SearchEngine {
    fun search(
        query: String,
        substances: List<SubstanceSummary>,
        mode: LibraryMode = LibraryMode.STANDARD,
        limit: Int = 60,
    ): List<SubstanceSummary> {
        val filtered = if (mode == LibraryMode.MEDICAL) {
            substances.filter { it.isApprovedMedicine || it.isCustom || it.category == SubstanceCategory.SUPPLEMENT || it.category == SubstanceCategory.VITAMIN || it.category == SubstanceCategory.MINERAL }
        } else substances

        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            return filtered.sortedWith(
                compareByDescending<SubstanceSummary> { it.isCustom }
                    .thenByDescending { it.popularity }
                    .thenBy { it.displayName }
            ).take(limit)
        }

        val scored = mutableListOf<Pair<Int, SubstanceSummary>>()
        for (s in filtered) {
            val dn = s.displayName.lowercase()
            val cn = s.canonicalName.lowercase()
            val aliasesLower = s.aliases.map { it.lowercase() }
            val score = when {
                dn == q || cn == q -> 100
                aliasesLower.any { it == q } -> 90
                dn.startsWith(q) || cn.startsWith(q) -> 80
                aliasesLower.any { it.startsWith(q) } -> 70
                dn.contains(q) || cn.contains(q) -> 60
                aliasesLower.any { it.contains(q) } -> 50
                q.length >= 3 && abs(dn.length - q.length) <= 2 && levenshtein(q, dn) <= 2 -> 30 - levenshtein(q, dn)
                q.length >= 3 && abs(cn.length - q.length) <= 2 && levenshtein(q, cn) <= 2 -> 28 - levenshtein(q, cn)
                else -> 0
            }
            if (score > 0) scored.add(score to s)
        }
        return scored.sortedWith(
            compareByDescending<Pair<Int, SubstanceSummary>> { it.first }
                .thenByDescending { it.second.isCustom }
                .thenByDescending { it.second.popularity }
                .thenBy { it.second.displayName }
        ).map { it.second }.take(limit)
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}

/** Deterministic category-seeded ARGB color generator for substance dots and curves. */
object SubstanceColorEngine {
    fun argbFor(name: String, category: SubstanceCategory, dark: Boolean = false): Long {
        val hash = name.trim().lowercase().hashCode()
        val jitter = ((hash and 0xFF) / 255f - 0.5f) * 20f
        val hue = ((category.hueSeed + jitter) % 360f + 360f) % 360f
        val sat = if (dark) 0.62f else 0.58f
        val light = if (dark) 0.68f else 0.44f
        return hslToArgb(hue, sat, light)
    }

    private fun hslToArgb(h: Float, s: Float, l: Float): Long {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}
