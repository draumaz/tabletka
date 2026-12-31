package xyz.draumaz.tabletka.domain

import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Pharmaceutical / Substance Identifier (PSID) utilities.
 * Format: P1-<FAMILY:14>-<stereo>-<salt>-<release>-<chk>
 * Check character uses ISO 7064 MOD 37,36 over "P1" + family + stereo + salt + release.
 */
object Psid {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    fun checkChar(payload: String): Char {
        var p = 36
        for (ch in payload) {
            val v = ALPHABET.indexOf(ch.uppercaseChar()).coerceAtLeast(0)
            p = (p + v) % 36
            if (p == 0) p = 36
            p = (2 * p) % 37
        }
        return ALPHABET[(37 - p) % 36]
    }

    fun generate(name: String, inchikey: String? = null, stereo: String = "0", salt: String = "0", release: String = "0"): String {
        val family = if (inchikey != null && inchikey.length >= 14 && inchikey.take(14).all { it in 'A'..'Z' }) {
            inchikey.take(14)
        } else {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(name.trim().lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
            val firstDigit = ((digest[0].toInt() and 0xFF) % 10).toString()
            val letters = buildString {
                for (i in 1..13) append(('A' + ((digest[i].toInt() and 0xFF) % 26)))
            }
            firstDigit + letters
        }
        val st = stereo.ifBlank { "0" }.uppercase(Locale.ROOT)
        val sa = salt.ifBlank { "0" }.uppercase(Locale.ROOT)
        val re = release.ifBlank { "0" }.uppercase(Locale.ROOT)
        val chk = checkChar("P1$family$st$sa$re")
        return "P1-$family-$st-$sa-$re-$chk"
    }

    fun isValid(psid: String): Boolean {
        val parts = psid.split('-')
        if (parts.size != 6 || parts[0] != "P1" || parts[1].length != 14 || parts[5].length != 1) return false
        val expected = checkChar(parts[0] + parts[1] + parts[2] + parts[3] + parts[4])
        return parts[5][0].uppercaseChar() == expected
    }

    /** Deterministic RFC-4122 v4 UUID from lowercased name SHA-256. */
    fun deterministicUuid(name: String): UUID {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(name.trim().lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        val bytes = hash.copyOfRange(0, 16)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        var msb = 0L
        var lsb = 0L
        for (i in 0..7) msb = (msb shl 8) or (bytes[i].toLong() and 0xFF)
        for (i in 8..15) lsb = (lsb shl 8) or (bytes[i].toLong() and 0xFF)
        return UUID(msb, lsb)
    }

    /** Canonical identity key combining PSID/name and optional form facets. */
    fun identityKey(
        substanceUid: String?,
        substance: String,
        isomer: String? = null,
        releaseForm: String? = null,
        saltForm: String? = null,
    ): String {
        val base = if (!substanceUid.isNullOrBlank()) substanceUid else substance.trim().lowercase(Locale.ROOT)
        fun facet(v: String?) = if (v.isNullOrBlank() || v == "0") null else v.trim()
        val i = facet(isomer)
        val r = facet(releaseForm)
        val s = facet(saltForm)
        return if (i == null && r == null && s == null) base
        else "$base#${i ?: "0"},${r ?: "0"},${s ?: "0"}"
    }
}
