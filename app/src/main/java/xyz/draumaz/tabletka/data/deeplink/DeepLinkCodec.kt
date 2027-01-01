package xyz.draumaz.tabletka.data.deeplink

import xyz.draumaz.tabletka.domain.MealState
import xyz.draumaz.tabletka.domain.RouteOfAdministration
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

sealed class DeepLinkTarget {
    data object ActiveNow : DeepLinkTarget()
    data class Tab(val tabKey: String) : DeepLinkTarget()
    data class QuickLog(
        val substance: String? = null,
        val amount: Double? = null,
        val unit: String? = null,
        val route: RouteOfAdministration? = null,
        val timestampMs: Long? = null,
        val meal: MealState? = null,
        val notes: String? = null,
        val tags: List<String> = emptyList(),
        val product: String? = null,
        val routine: String? = null,
    ) : DeepLinkTarget()
    data class Substance(val name: String) : DeepLinkTarget()
    data class Session(val id: String) : DeepLinkTarget()
    data class Tool(val id: String) : DeepLinkTarget()
    data class Insight(val id: String) : DeepLinkTarget()
    data class Inventory(val itemId: String? = null) : DeepLinkTarget()
    data object Settings : DeepLinkTarget()
}

/**
 * Parses tabletka:// and piru:// deep links.
 * QuickLog links ALWAYS stage for user review — they never auto-save to the journal.
 */
object DeepLinkCodec {
    fun parse(urlString: String): DeepLinkTarget? {
        val uri = try { URI(urlString.trim()) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "tabletka" && scheme != "piru") return null
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }.map { decode(it) }
        val query = parseQuery(uri.rawQuery)

        return when (host) {
            "active" -> DeepLinkTarget.ActiveNow
            "journal", "day" -> DeepLinkTarget.Tab("journal")
            "library" -> DeepLinkTarget.Tool("library")
            "tools" -> DeepLinkTarget.Tab("tools")
            "insights" -> DeepLinkTarget.Tab("insights")
            "settings" -> DeepLinkTarget.Settings
            "quicklog" -> DeepLinkTarget.QuickLog(
                substance = query["substance"],
                amount = query["amount"]?.toDoubleOrNull(),
                unit = query["unit"],
                route = query["route"]?.let { RouteOfAdministration.parse(it) },
                timestampMs = query["time"]?.let { parseTime(it) },
                meal = MealState.parse(query["meal"]),
                notes = query["notes"],
                tags = query["tags"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                product = query["product"],
                routine = query["routine"],
            )
            "substance" -> segments.firstOrNull()?.let { DeepLinkTarget.Substance(it) }
            "session" -> segments.firstOrNull()?.let { DeepLinkTarget.Session(it) }
            "tool" -> segments.firstOrNull()?.let { DeepLinkTarget.Tool(it) }
            "insight" -> segments.firstOrNull()?.let { DeepLinkTarget.Insight(it) }
            "inventory" -> DeepLinkTarget.Inventory(segments.firstOrNull())
            else -> null
        }
    }

    private fun decode(raw: String): String =
        try { URLDecoder.decode(raw, "UTF-8") } catch (_: Exception) { raw }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (part in rawQuery.split('&')) {
            val eq = part.indexOf('=')
            if (eq > 0) {
                map[decode(part.substring(0, eq)).lowercase(Locale.ROOT)] = decode(part.substring(eq + 1))
            }
        }
        return map
    }

    private fun parseTime(raw: String): Long? {
        raw.toLongOrNull()?.let { return if (it > 10_000_000_000L) it else it * 1000L }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm",
        )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                return fmt.parse(raw)?.time
            } catch (_: Exception) {
                // try next
            }
        }
        return null
    }
}
