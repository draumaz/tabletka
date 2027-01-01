package xyz.draumaz.tabletka.updates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private val assetHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com",
    "github-releases.githubusercontent.com")

internal fun trustedRedirect(uri: URI): Boolean = uri.scheme == "https" &&
    uri.rawAuthority in assetHosts && uri.fragment == null

internal class RateLimited : IOException()
internal class InvalidUpdate : IOException()

/** Only the public release endpoint and a selected, uploaded release asset are requested. */
internal object ReleaseClient {
    private fun connect(uri: URI, accept: String) = (uri.toURL().openConnection() as HttpsURLConnection).apply {
        connectTimeout = 12_000
        readTimeout = 20_000
        instanceFollowRedirects = false
        useCaches = false
        setRequestProperty("User-Agent", "Tabletka-Android")
        setRequestProperty("Accept", accept)
        setRequestProperty("Accept-Encoding", "identity")
    }

    suspend fun latest(installed: String): ReleaseCheck = withContext(Dispatchers.IO) {
        val request = connect(URI(LATEST_RELEASE), "application/vnd.github+json")
        try {
            when (request.responseCode) {
                404 -> ReleaseCheck.Unpublished
                403, 429 -> throw RateLimited()
                200 -> {
                    val json = request.inputStream.bufferedReader().use { input ->
                        val buffer = CharArray(8192)
                        buildString {
                            while (true) {
                                val n = input.read(buffer)
                                if (n == -1) break
                                require(length + n <= 1_048_576)
                                append(buffer, 0, n)
                            }
                        }
                    }
                    parseRelease(json, installed)
                }
                else -> throw IOException("Could not check releases")
            }
        } finally {
            request.disconnect()
        }
    }

    suspend fun download(apk: ReleaseApk, file: File, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        var url = URI(apk.url)
        require(url.scheme == "https" && url.rawAuthority == "github.com" &&
            url.path.startsWith("/draumaz/tabletka/releases/download/"))
        repeat(4) {
            ensureActive()
            val request = connect(url, "application/octet-stream")
            try {
                when (request.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val next = url.resolve(request.getHeaderField("Location") ?: throw InvalidUpdate())
                        if (!trustedRedirect(next)) throw InvalidUpdate()
                        url = next
                    }
                    200 -> {
                        request.inputStream.use { input ->
                            file.outputStream().buffered().use { output ->
                                checkApkBytes(input, apk, output, progress)
                            }
                        }
                        return@withContext
                    }
                    403, 429 -> throw RateLimited()
                    else -> throw IOException("Could not download the release")
                }
            } finally {
                request.disconnect()
            }
        }
        throw InvalidUpdate()
    }
}

internal suspend fun checkApkBytes(
    source: InputStream, apk: ReleaseApk, output: OutputStream? = null, progress: (Float) -> Unit = {},
) {
    if (apk.bytes !in 1..MAX_APK_BYTES) throw InvalidUpdate()
    val digest = MessageDigest.getInstance("SHA-256")
    var written = 0L
    var lastPercent = -1
    val bytes = ByteArray(64 * 1024)
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = source.read(bytes)
        if (n == -1) break
        currentCoroutineContext().ensureActive()
        written += n
        if (written > apk.bytes) throw InvalidUpdate()
        digest.update(bytes, 0, n)
        output?.write(bytes, 0, n)
        val percent = (written * 100 / apk.bytes).toInt()
        if (percent > lastPercent) {
            progress(percent / 100f)
            lastPercent = percent
        }
    }
    if (written != apk.bytes || (apk.sha256 != null && digest.digest().toHexString() != apk.sha256)) {
        throw InvalidUpdate()
    }
}
