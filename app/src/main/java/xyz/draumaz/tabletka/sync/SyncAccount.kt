package xyz.draumaz.tabletka.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The URL and journal are authenticated with the secret. Changing servers
 * always requires an explicit, fresh pairing. */
@Suppress("UseKtx") // Pairing and disconnect must verify the synchronous commit result.
internal class SyncAccount(context: Context) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    val url get() = prefs.getString("url", null)
    val journal get() = prefs.getString("journal", null)
    val automatic get() = prefs.getBoolean("automatic", false)
    val lastSync get() = prefs.getLong("synced", 0)
    val conflicts get() = prefs.getInt("conflicts", 0)

    fun setAutomatic(value: Boolean) = prefs.edit { putBoolean("automatic", value) }
    fun recordSuccess(time: Long) = prefs.edit { putLong("synced", time) }
    fun conflicts(count: Int) = prefs.edit { putInt("conflicts", count) }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun aad(url: String, id: String) = "$url\n$id".toByteArray()
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    fun save(server: SyncEndpoint, journal: String, token: String, automatic: Boolean) {
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
        val cipher = cipher().apply {
            init(Cipher.ENCRYPT_MODE, key)
            updateAAD(aad(server.base, journal))
        }
        val encoder = Base64.getEncoder()
        val encrypted = cipher.doFinal(token.toByteArray())
        check(prefs.edit().clear()
            .putString("url", server.base).putString("journal", journal)
            .putString("key", encoder.encodeToString(encrypted)).putString("iv", encoder.encodeToString(cipher.iv))
            .putBoolean("automatic", automatic).commit())
    }

    fun client(url: String, journal: String): SyncClient {
        val token = try {
            val key = store().getKey(ALIAS, null) as SecretKey
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(prefs.getString("iv", ""))
            val cipher = cipher().apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                updateAAD(aad(url, journal))
            }
            String(cipher.doFinal(decoder.decode(prefs.getString("key", ""))), Charsets.UTF_8)
        } catch (_: Exception) {
            throw SyncException(SyncIssue.KEY)
        }
        return SyncClient(SyncEndpoint.parse(url), token)
    }

    fun clear() {
        check(prefs.edit().clear().commit())
        store().deleteEntry(ALIAS)
    }

    companion object {
        private const val ALIAS = "tabletka.sync.token.v1"
    }
}
