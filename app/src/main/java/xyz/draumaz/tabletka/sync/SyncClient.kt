package xyz.draumaz.tabletka.sync

import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import javax.net.ssl.SSLException

internal enum class SyncIssue {
    ADDRESS, TOKEN, LOCAL_PERMISSION, OFFLINE, TLS, AUTH, SERVER, SERVER_CHANGED,
    BUSY, TOO_LARGE, INVALID_RESPONSE, KEY, STORAGE,
}

internal class SyncException(val issue: SyncIssue) : IOException(issue.name)

/** HTTP is only an explicit option for a trusted, numeric private network address.
 * Never resolve a public name to decide whether it is safe to send the token. */
internal class SyncEndpoint private constructor(val base: String, val local: Boolean) {
    val cleartext get() = base.startsWith("http://")

    companion object {
        fun parse(input: String): SyncEndpoint {
            val uri = runCatching { URI(input.trim()) }.getOrNull() ?: throw SyncException(SyncIssue.ADDRESS)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase() ?: throw SyncException(SyncIssue.ADDRESS)
            val path = uri.rawPath.orEmpty()
            val local = privateAddress(host) || host == "localhost"
            if (uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
                uri.port != -1 && uri.port !in 1..65535 || uri.rawAuthority.endsWith(":") ||
                !path.matches(Regex("[a-zA-Z0-9._~/\\-]*")) || path.split('/').any { it == "." || it == ".." } ||
                (scheme != "https" && !(scheme == "http" && local))
            ) throw SyncException(SyncIssue.ADDRESS)
            return SyncEndpoint("$scheme://${uri.rawAuthority}${path.trimEnd('/')}/", local || host.endsWith(".local"))
        }

        private fun privateAddress(host: String): Boolean {
            val address = host.removeSurrounding("[", "]")
            if (':' in address && address.matches(Regex("[0-9a-f:]+"))) {
                val ip = runCatching { InetAddress.getByName(address) }.getOrNull() ?: return false
                return ip.isLoopbackAddress || ip.isLinkLocalAddress || (ip.address[0].toInt() and 0xfe) == 0xfc
            }
            val parts = address.split('.')
            if (parts.size != 4) return false
            val ip = parts.map {
                val n = it.toIntOrNull() ?: return false
                if (n !in 0..255 || it != n.toString()) return false
                n
            }
            return ip[0] == 127 || ip[0] == 10 || ip[0] == 172 && ip[1] in 16..31 ||
                ip[0] == 192 && ip[1] == 168 || ip[0] == 100 && ip[1] in 64..127
        }
    }
}

internal class SyncClient(private val endpoint: SyncEndpoint, private val token: String) {
    init {
        if (token.length !in 32..256 || token.any { it.code !in 33..126 }) throw SyncException(SyncIssue.TOKEN)
    }

    fun ping() = request("ping")

    fun pull(journal: String, since: Long): RemoteState {
        val remote = request("sync?since=$since", pull = true)
        if (remote.journal != journal || remote.revision < since) throw SyncException(SyncIssue.SERVER_CHANGED)
        return remote
    }

    fun push(body: JsonValue.Obj) = request("sync", body)

    private fun request(path: String, body: JsonValue.Obj? = null, pull: Boolean = false): RemoteState {
        val address = URI(endpoint.base).resolve("v1/$path").toURL()
        val url = if (endpoint.cleartext) address.openConnection(Proxy.NO_PROXY) else address.openConnection()
        val connection = url as HttpURLConnection
        try {
            connection.apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    val bytes = JsonCodec.stringify(body).toByteArray()
                    if (bytes.size > MAX_SYNC_BYTES) throw SyncException(SyncIssue.TOO_LARGE)
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    setFixedLengthStreamingMode(bytes.size)
                    doOutput = true
                    outputStream.use { it.write(bytes) }
                }
            }
            when (connection.responseCode) {
                200 -> Unit
                401, 403 -> throw SyncException(SyncIssue.AUTH)
                409 -> throw SyncException(if (pull) SyncIssue.SERVER_CHANGED else SyncIssue.BUSY)
                413 -> throw SyncException(SyncIssue.TOO_LARGE)
                else -> throw SyncException(SyncIssue.SERVER)
            }
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (bytes.size() + n > MAX_SYNC_BYTES) throw SyncException(SyncIssue.TOO_LARGE)
                    bytes.write(buf, 0, n)
                }
            }
            return try {
                RemoteState.parse(JsonCodec.parse(bytes.toString("UTF-8")) as JsonValue.Obj, pull)
            } catch (_: Exception) {
                throw SyncException(SyncIssue.INVALID_RESPONSE)
            }
        } catch (e: SyncException) {
            throw e
        } catch (_: SSLException) {
            throw SyncException(SyncIssue.TLS)
        } catch (_: IOException) {
            throw SyncException(SyncIssue.OFFLINE)
        } finally {
            connection.disconnect()
        }
    }
}
