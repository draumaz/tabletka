package xyz.draumaz.tabletka.data.backup

import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Authenticated AES-256-GCM encrypted backup codec with PBKDF2-HMAC-SHA256
 * key derivation (600,000 rounds default, 16-byte random salt, NFC-normalized passphrase)
 * and deterministic header Associated Data (AAD).
 */
object BackupCrypto {
    const val FORMAT_VERSION = 1
    const val DEFAULT_ROUNDS = 600_000
    const val MIN_ROUNDS = 100_000
    const val MAX_ROUNDS = 10_000_000
    const val SALT_BYTES = 16
    const val NONCE_BYTES = 12
    const val TAG_BITS = 128
    const val KEY_BYTES = 32
    const val KDF_ALG = "pbkdf2-hmac-sha256"

    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also { random.nextBytes(it) }

    fun keyId(key: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(key)
        return hash.take(8).joinToString("") { "%02x".format(it) }
    }

    fun deriveKey(passphrase: String, salt: ByteArray, rounds: Int = DEFAULT_ROUNDS): ByteArray {
        require(rounds in MIN_ROUNDS..MAX_ROUNDS) { "KDF rounds out of safe range" }
        val normalized = Normalizer.normalize(passphrase, Normalizer.Form.NFC)
        val spec = PBEKeySpec(normalized.toCharArray(), salt, rounds, KEY_BYTES * 8)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return skf.generateSecret(spec).encoded
    }

    fun hashPin(pin: String, salt: ByteArray, rounds: Int = 120_000): String {
        val derived = deriveKey(pin, salt, rounds)
        return Base64.getEncoder().encodeToString(derived)
    }

    fun verifyPin(pin: String, salt: ByteArray, expectedBase64: String, rounds: Int = 120_000): Boolean {
        val actual = deriveKey(pin, salt, rounds)
        val expected = Base64.getDecoder().decode(expectedBase64)
        return MessageDigest.isEqual(actual, expected)
    }

    /** Formats a 32-byte key as 64 uppercase hex chars grouped in 4-char blocks. */
    fun formatManualKey(key: ByteArray): String {
        val hex = key.joinToString("") { "%02X".format(it) }
        return hex.chunked(4).joinToString(" ")
    }

    fun parseManualKey(text: String): ByteArray {
        val hex = text.filter { !it.isWhitespace() && it != '-' }.uppercase(Locale.ROOT)
        require(hex.length == 64 && hex.all { it in '0'..'9' || it in 'A'..'F' }) {
            "Expected a 64-character hexadecimal backup key"
        }
        return ByteArray(32) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun buildAad(
        format: Int,
        kind: String,
        kdfAlg: String?,
        rounds: Int?,
        saltB64: String?,
        keyId: String?,
    ): ByteArray {
        val lines = mutableListOf(
            "piru.backup.header.v$format",
            "kind=$kind",
        )
        if (kdfAlg != null && rounds != null && saltB64 != null) {
            lines.add("kdf=$kdfAlg")
            lines.add("rounds=$rounds")
            lines.add("salt=$saltB64")
        }
        if (keyId != null) lines.add("keyID=$keyId")
        return lines.joinToString("\n").toByteArray(Charsets.UTF_8)
    }

    private fun isoNow(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    fun sealWithPassphrase(
        plaintext: ByteArray,
        passphrase: String,
        appVersion: String,
        rounds: Int = DEFAULT_ROUNDS,
    ): String {
        val salt = randomBytes(SALT_BYTES)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val key = deriveKey(passphrase, salt, rounds)
        val kid = keyId(key)
        val nonce = randomBytes(NONCE_BYTES)
        val aad = buildAad(FORMAT_VERSION, "passphrase", KDF_ALG, rounds, saltB64, kid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val cipherAndTag = cipher.doFinal(plaintext)
        val combined = nonce + cipherAndTag
        val env = JsonCodec.objOf(
            "format" to JsonCodec.num(FORMAT_VERSION),
            "kind" to JsonCodec.str("passphrase"),
            "kdf" to JsonCodec.objOf(
                "algorithm" to JsonCodec.str(KDF_ALG),
                "salt" to JsonCodec.str(saltB64),
                "rounds" to JsonCodec.num(rounds),
            ),
            "keyID" to JsonCodec.str(kid),
            "sealed" to JsonCodec.str(Base64.getEncoder().encodeToString(combined)),
            "createdAt" to JsonCodec.str(isoNow()),
            "appVersion" to JsonCodec.str(appVersion),
        )
        return JsonCodec.stringify(env, pretty = true, sortKeys = true)
    }

    fun openWithPassphrase(envelopeJson: String, passphrase: String): ByteArray {
        val root = JsonCodec.parse(envelopeJson) as? JsonValue.Obj
            ?: throw IllegalArgumentException("Invalid backup envelope")
        val format = root.int("format") ?: throw IllegalArgumentException("Missing format")
        val kind = root.str("kind") ?: throw IllegalArgumentException("Missing kind")
        if (kind != "passphrase") throw IllegalArgumentException("Backup is not passphrase-encrypted")
        val kdf = root.obj("kdf") ?: throw IllegalArgumentException("Missing KDF metadata")
        val alg = kdf.str("algorithm") ?: throw IllegalArgumentException("Missing KDF algorithm")
        val saltB64 = kdf.str("salt") ?: throw IllegalArgumentException("Missing KDF salt")
        val rounds = kdf.int("rounds") ?: throw IllegalArgumentException("Missing KDF rounds")
        val kid = root.str("keyID")
        val sealedB64 = root.str("sealed") ?: throw IllegalArgumentException("Missing sealed payload")
        require(alg == KDF_ALG) { "Unsupported KDF algorithm: $alg" }
        val salt = Base64.getDecoder().decode(saltB64)
        val key = deriveKey(passphrase, salt, rounds)
        val combined = Base64.getDecoder().decode(sealedB64)
        require(combined.size > NONCE_BYTES + 16) { "Truncated encrypted payload" }
        val nonce = combined.copyOfRange(0, NONCE_BYTES)
        val cipherAndTag = combined.copyOfRange(NONCE_BYTES, combined.size)
        val aad = buildAad(format, kind, alg, rounds, saltB64, kid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(cipherAndTag)
    }

    fun sealWithKey(plaintext: ByteArray, key: ByteArray, appVersion: String): String {
        require(key.size == KEY_BYTES) { "Key must be 32 bytes" }
        val kid = keyId(key)
        val nonce = randomBytes(NONCE_BYTES)
        val aad = buildAad(FORMAT_VERSION, "deviceKey", null, null, null, kid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val combined = nonce + cipher.doFinal(plaintext)
        val env = JsonCodec.objOf(
            "format" to JsonCodec.num(FORMAT_VERSION),
            "kind" to JsonCodec.str("deviceKey"),
            "keyID" to JsonCodec.str(kid),
            "sealed" to JsonCodec.str(Base64.getEncoder().encodeToString(combined)),
            "createdAt" to JsonCodec.str(isoNow()),
            "appVersion" to JsonCodec.str(appVersion),
        )
        return JsonCodec.stringify(env, pretty = true, sortKeys = true)
    }

    fun openWithKey(envelopeJson: String, key: ByteArray): ByteArray {
        val root = JsonCodec.parse(envelopeJson) as? JsonValue.Obj
            ?: throw IllegalArgumentException("Invalid backup envelope")
        val format = root.int("format") ?: throw IllegalArgumentException("Missing format")
        val kind = root.str("kind") ?: throw IllegalArgumentException("Missing kind")
        val kid = root.str("keyID")
        val sealedB64 = root.str("sealed") ?: throw IllegalArgumentException("Missing sealed payload")
        val combined = Base64.getDecoder().decode(sealedB64)
        val nonce = combined.copyOfRange(0, NONCE_BYTES)
        val cipherAndTag = combined.copyOfRange(NONCE_BYTES, combined.size)
        val aad = buildAad(format, kind, null, null, null, kid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(cipherAndTag)
    }

    /** Computes deterministic SHA-256 content digest ignoring exportedAt and appVersion. */
    fun revisionDigest(exportJson: String): String {
        val root = JsonCodec.parse(exportJson) as? JsonValue.Obj ?: return ""
        val cleaned = LinkedHashMap<String, JsonValue>()
        for ((k, v) in root.entries) {
            if (k == "exportedAt" || k == "appVersion") continue
            cleaned[k] = v
        }
        val canonical = JsonCodec.stringify(JsonValue.Obj(cleaned), pretty = false, sortKeys = true)
        val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return hash.joinToString("") { "%02x".format(it) }
    }
}
