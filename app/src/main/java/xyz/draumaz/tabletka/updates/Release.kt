package xyz.draumaz.tabletka.updates

import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import java.net.URI

internal const val RELEASES_PAGE = "https://github.com/draumaz/tabletka/releases"
internal const val LATEST_RELEASE = "https://api.github.com/repos/draumaz/tabletka/releases/latest"
internal const val MAX_APK_BYTES = 128L * 1024 * 1024

internal data class ReleaseApk(val url: String, val bytes: Long, val sha256: String?)
internal data class Release(val version: String, val tag: String, val notes: String, val apk: ReleaseApk?) {
    val page: String get() = "$RELEASES_PAGE/tag/$tag"
}

internal sealed interface ReleaseCheck {
    data object Unpublished : ReleaseCheck
    data object Current : ReleaseCheck
    data class Available(val release: Release) : ReleaseCheck
}

private val stableTag = Regex("""[vV]?([0-9]{1,9}(?:\.[0-9]{1,9}){0,3})(?:\+[a-zA-Z0-9.-]+)?""")
private val excludedBuild = Regex("""(?:^|[-_.])(debug|unsigned|wear|watch|test|androidtest|split|x86|arm64|armeabi)(?:[-_.]|$)""", RegexOption.IGNORE_CASE)
private val checksum = Regex("sha256:([A-Fa-f0-9]{64})")

private fun components(version: String): List<Int> {
    val numeric = requireNotNull(stableTag.matchEntire(version)).groupValues[1]
    val values = numeric.split('.').map(String::toInt)
    return List(4) { values.getOrElse(it) { 0 } }
}

internal fun compareVersions(left: String, right: String): Int {
    val a = components(left)
    val b = components(right)
    for (i in a.indices) if (a[i] != b[i]) return a[i].compareTo(b[i])
    return 0
}

internal fun parseRelease(json: String, installed: String): ReleaseCheck {
    val data = JsonCodec.parse(json) as? JsonValue.Obj ?: error("Invalid release")
    if (data.bool("draft") == true || data.bool("prerelease") == true) return ReleaseCheck.Unpublished
    val tag = requireNotNull(data.str("tag_name")).trim()
    val version = requireNotNull(stableTag.matchEntire(tag)).groupValues[1]
    if (compareVersions(version, installed) <= 0) return ReleaseCheck.Current

    val apk = data.arr("assets")?.items.orEmpty().mapNotNull { value ->
        val asset = value as? JsonValue.Obj ?: return@mapNotNull null
        val name = asset.str("name") ?: return@mapNotNull null
        if (asset.str("state") != "uploaded" || !name.endsWith(".apk", true) ||
            excludedBuild.containsMatchIn(name) || '/' in name || '\\' in name) return@mapNotNull null
        val bytes = asset.long("size")?.takeIf { it in 1..MAX_APK_BYTES } ?: return@mapNotNull null
        val url = asset.str("browser_download_url") ?: return@mapNotNull null
        val uri = runCatching { URI(url) }.getOrNull() ?: return@mapNotNull null
        if (uri.scheme != "https" || uri.rawAuthority != "github.com" ||
            uri.path != "/draumaz/tabletka/releases/download/$tag/$name" ||
            uri.rawQuery != null || uri.rawFragment != null) return@mapNotNull null
        val digest = when (val field = asset["digest"]) {
            null, JsonValue.Null -> null
            else -> checksum.matchEntire((field as? JsonValue.Str)?.value.orEmpty())
                ?.groupValues?.get(1)?.lowercase() ?: return@mapNotNull null
        }
        val score = (if (name.startsWith("tabletka", true)) 2 else 0) +
            (if (name.contains("universal", true)) 1 else 0)
        score to ReleaseApk(url, bytes, digest)
    }.maxByOrNull { it.first }?.second
    val notes = data.str("body").orEmpty().take(8_000).lineSequence().joinToString("\n") {
        val line = it.trim().trimStart('#').trimStart()
        if (line.startsWith("- ")) "• ${line.drop(2)}" else line
    }.replace("**", "").trim()
    return ReleaseCheck.Available(Release(version, tag, notes, apk))
}

internal const val DEFAULT_AUTOMATIC_CHECKS = true
internal const val CHECK_INTERVAL_MS = 6 * 60 * 60_000L

internal fun shouldCheck(enabled: Boolean, lastAttempt: Long, now: Long): Boolean =
    enabled && (lastAttempt <= 0L || now < lastAttempt || now - lastAttempt >= CHECK_INTERVAL_MS)
