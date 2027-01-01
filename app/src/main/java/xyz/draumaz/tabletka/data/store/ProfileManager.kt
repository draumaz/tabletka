package xyz.draumaz.tabletka.data.store

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import xyz.draumaz.tabletka.data.backup.BackupCrypto
import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.domain.ProfileMeta
import java.util.UUID

/**
 * Manages isolated local journal profiles, App Lock PIN verification,
 * and optional Decoy Journal PIN routing (PBKDF2-HMAC-SHA256 salted hashes).
 */
class ProfileManager(private val context: Context, private val onPrivacyChanged: () -> Unit = {}) {
    private val prefs = context.getSharedPreferences("tabletka_profiles", Context.MODE_PRIVATE)

    fun loadProfiles(): List<ProfileMeta> {
        val raw = prefs.getString("profiles_json", null)
        val parsed = raw?.let {
            try {
                (JsonCodec.parse(it) as? JsonValue.Arr)?.items?.mapNotNull { n ->
                    val o = n as? JsonValue.Obj ?: return@mapNotNull null
                    ProfileMeta(
                        id = o.str("id") ?: return@mapNotNull null,
                        name = o.str("name") ?: "Personal",
                        isOwner = o.bool("isOwner") ?: false,
                        isDecoy = o.bool("isDecoy") ?: false,
                        colorHue = o.num("colorHue")?.toFloat() ?: 268f,
                        createdAtMs = o.long("createdAtMs") ?: 0L,
                    )
                }
            } catch (_: Exception) { null }
        }.orEmpty()
        if (parsed.isNotEmpty()) return parsed
        val default = listOf(ProfileMeta(id = OWNER_ID, name = "Personal", isOwner = true))
        saveProfiles(default)
        return default
    }

    fun saveProfiles(profiles: List<ProfileMeta>) {
        val arr = JsonCodec.arr(profiles.map {
            JsonCodec.objOf(
                "id" to JsonCodec.str(it.id),
                "name" to JsonCodec.str(it.name),
                "isOwner" to JsonCodec.bool(it.isOwner),
                "isDecoy" to JsonCodec.bool(it.isDecoy),
                "colorHue" to JsonCodec.num(it.colorHue),
                "createdAtMs" to JsonCodec.num(it.createdAtMs),
            )
        })
        prefs.edit { putString("profiles_json", JsonCodec.stringify(arr)) }
    }

    fun activeProfileId(): String = prefs.getString("active_profile", OWNER_ID) ?: OWNER_ID

    fun setActiveProfileId(id: String) {
        prefs.edit { putString("active_profile", id) }
        onPrivacyChanged()
    }

    fun createProfile(name: String, isDecoy: Boolean = false): ProfileMeta {
        val current = loadProfiles().toMutableList()
        val meta = ProfileMeta(
            id = if (isDecoy) DECOY_ID else UUID.randomUUID().toString().take(8),
            name = name.trim().ifBlank { if (isDecoy) "Daily Log" else "Profile" },
            isOwner = false,
            isDecoy = isDecoy,
            colorHue = listOf(168f, 20f, 210f, 320f, 45f)[current.size % 5],
        )
        current.removeAll { isDecoy && it.isDecoy }
        current.add(meta)
        saveProfiles(current)
        return meta
    }

    fun deleteProfile(id: String) {
        val current = loadProfiles().filterNot { it.id == id && !it.isOwner }
        saveProfiles(current)
        context.deleteDatabase("journal_${id.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.db")
        if (activeProfileId() == id) setActiveProfileId(OWNER_ID)
    }

    // --- App Lock & Decoy PIN ---
    val isLockEnabled: Boolean get() = prefs.getString("main_pin_hash", null) != null
    val hasDecoyPin: Boolean get() = prefs.getString("decoy_pin_hash", null) != null
    var lockDelaySeconds: Int
        get() = prefs.getInt("lock_delay_s", 0)
        set(value) { prefs.edit { putInt("lock_delay_s", value) } }

    fun setMainPin(pin: String?) {
        if (pin.isNullOrBlank()) {
            prefs.edit { remove("main_pin_hash").remove("main_pin_salt").remove("decoy_pin_hash").remove("decoy_pin_salt") }
        } else {
            val salt = BackupCrypto.randomBytes(16)
            val hash = BackupCrypto.hashPin(pin, salt)
            prefs.edit {
                putString("main_pin_hash", hash)
                putString("main_pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            }
        }
        onPrivacyChanged()
    }

    fun setDecoyPin(pin: String?) {
        if (pin.isNullOrBlank()) {
            prefs.edit { remove("decoy_pin_hash").remove("decoy_pin_salt") }
        } else {
            createProfile("Personal", isDecoy = true)
            val salt = BackupCrypto.randomBytes(16)
            val hash = BackupCrypto.hashPin(pin, salt)
            prefs.edit {
                putString("decoy_pin_hash", hash)
                putString("decoy_pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            }
        }
    }

    enum class UnlockResult { INVALID, MAIN, DECOY }

    fun verifyPin(pin: String): UnlockResult {
        val mHash = prefs.getString("main_pin_hash", null) ?: return UnlockResult.MAIN
        val mSalt = prefs.getString("main_pin_salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (mSalt != null && BackupCrypto.verifyPin(pin, mSalt, mHash)) return UnlockResult.MAIN
        val dHash = prefs.getString("decoy_pin_hash", null)
        val dSalt = prefs.getString("decoy_pin_salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (dHash != null && dSalt != null && BackupCrypto.verifyPin(pin, dSalt, dHash)) return UnlockResult.DECOY
        return UnlockResult.INVALID
    }

    companion object {
        const val OWNER_ID = "owner"
        const val DECOY_ID = "decoy"
    }
}
