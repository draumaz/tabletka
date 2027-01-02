package xyz.draumaz.tabletka.domain

import java.util.UUID

private const val CAFFEINE = "Caffeine"
private const val SUSTENANCE = "Sustenance"

// The food describes where a dose came from. Keep its name for the notification
// and entry details, including imports saved before the title was corrected.
internal val DoseEntry.isSustenanceCaffeine: Boolean
    get() = substance == CAFFEINE && SUSTENANCE in tags

/** The sender supplies a food-log UUID, never an arbitrary journal key or substance. */
internal fun caffeineDose(
    logId: String, food: String, mg: Double, timeMs: Long, estimated: Boolean,
): DoseEntry? {
    if (mg !in 0.01..10_000.0 || timeMs <= 0 || food.isBlank() || food.length > 120) return null
    val uuid = try {
        UUID.fromString(logId)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (uuid.toString() != logId) return null
    return DoseEntry(
        id = UUID.nameUUIDFromBytes("sustenance:$logId".toByteArray()).toString(),
        substance = CAFFEINE,
        amount = mg,
        timestampMs = timeMs,
        productName = food.trim(),
        tags = listOf(SUSTENANCE),
        isApproximate = estimated,
        isExcludedFromInventory = true,
    )
}
