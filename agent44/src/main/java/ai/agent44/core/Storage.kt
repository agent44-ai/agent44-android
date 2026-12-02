package ai.agent44.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where the SDK keeps its few on-device values (the anonymous id, the signed-in user id,
 * the last app version, seen in-app messages, the push token, unsent messages).
 */
interface Agent44Storage {
    suspend fun read(key: String): String?

    /** Stores [value] under [key]; null deletes it. */
    suspend fun write(key: String, value: String?)

    companion object {
        /**
         * The recommended storage with identity verification: the user id and signature
         * in the Android Keystore ([KeystoreStorage]), everything else in
         * [SharedPreferencesStorage].
         */
        @JvmStatic
        fun secureIdentity(context: Context): Agent44Storage =
            SecureIdentityStorage(secure = KeystoreStorage(context), storage = SharedPreferencesStorage(context))
    }
}

/**
 * The default: the app's private SharedPreferences file `agent44.xml` (so the SDK's
 * values can be left out of backups without touching the app's own).
 */
class SharedPreferencesStorage(context: Context, name: String = FILE_NAME) : Agent44Storage {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override suspend fun read(key: String): String? = prefs.getString(key, null)

    override suspend fun write(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    companion object {
        const val FILE_NAME = "agent44"
    }
}

/** Keeps values in memory only. For tests, or apps that don't want anything stored. */
class MemoryStorage(initial: Map<String, String> = emptyMap()) : Agent44Storage {
    val values: MutableMap<String, String> = initial.toMutableMap()

    override suspend fun read(key: String): String? = synchronized(values) { values[key] }

    override suspend fun write(key: String, value: String?) {
        synchronized(values) { if (value == null) values.remove(key) else values[key] = value }
    }
}

/**
 * Values encrypted with AES-GCM under a key kept in the Android Keystore, stored in the
 * private SharedPreferences file `agent44_secure.xml`.
 *
 * The key never leaves the device and isn't backed up, so a backup restored on another
 * phone carries ciphertext that can't be read there: reads then return null (and drop
 * it), and the SDK starts signed out instead of acting as the previous phone's user.
 */
class KeystoreStorage(context: Context, private val alias: String = KEY_ALIAS, name: String = FILE_NAME) : Agent44Storage {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        val stored = prefs.getString(key, null) ?: return@withContext null
        try {
            decrypt(stored)
        } catch (e: Exception) {
            // Restored from another device's backup, or the key was lost: unreadable for good.
            prefs.edit().remove(key).apply()
            throw e
        }
    }

    override suspend fun write(key: String, value: String?) = withContext(Dispatchers.IO) {
        if (value == null) {
            if (!prefs.edit().remove(key).commit()) throw IllegalStateException("Couldn't delete $key")
        } else {
            if (!prefs.edit().putString(key, encrypt(value)).commit()) throw IllegalStateException("Couldn't write $key")
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .apply { if (Build.VERSION.SDK_INT >= 28) setUnlockedDeviceRequired(false) }
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + cipher.iv.size + sealed.size)
        out[0] = cipher.iv.size.toByte()
        System.arraycopy(cipher.iv, 0, out, 1, cipher.iv.size)
        System.arraycopy(sealed, 0, out, 1 + cipher.iv.size, sealed.size)
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val ivLength = bytes[0].toInt()
        val iv = bytes.copyOfRange(1, 1 + ivLength)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(bytes, 1 + ivLength, bytes.size - 1 - ivLength), Charsets.UTF_8)
    }

    companion object {
        const val KEY_ALIAS = "ai.agent44.identity"
        const val FILE_NAME = "agent44_secure"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * Keeps the signed-in user (their id and identity-verification hash) in [secure], and
 * everything else in [storage].
 *
 * * A user id and hash kept in [storage] by an earlier setup move to [secure] the first
 *   time they're read, so a signed-in user stays signed in.
 * * Values in [secure] count only once this install has written them (it notes that in
 *   [storage]), so a store that outlives the install can't bring back the last user.
 * * If [secure] can't be read (a backup restored on another phone, whose Keystore key
 *   isn't there), the SDK runs signed out rather than failing to start. If it can't
 *   delete, the stored identity is ignored from then on, so a sign-out holds.
 */
class SecureIdentityStorage(val secure: Agent44Storage, val storage: Agent44Storage) : Agent44Storage {
    override suspend fun read(key: String): String? {
        if (key !in SECURE_KEYS) return storage.read(key)
        val legacy = storage.read(key)
        if (legacy != null) {
            moveToSecure()
            return legacy
        }
        if (storage.read(MARKER_KEY) == null) return null
        return try {
            secure.read(key)
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.STORAGE, e, "agent44: reading \"$key\" from secure storage failed: $e")
            null
        }
    }

    private suspend fun moveToSecure() {
        try {
            val first = storage.read(MARKER_KEY) == null
            for (key in SECURE_KEYS) {
                val value = storage.read(key)
                if (value != null || first) write(key, value)
            }
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.STORAGE, e, "agent44: moving the user to secure storage failed: $e")
        }
    }

    override suspend fun write(key: String, value: String?) {
        if (key !in SECURE_KEYS) return storage.write(key, value)
        if (value == null) {
            try {
                secure.write(key, null)
            } catch (e: Exception) {
                sdkError(Agent44ErrorContext.STORAGE, e, "agent44: deleting \"$key\" from secure storage failed: $e")
                storage.write(MARKER_KEY, null)
            }
        } else {
            // Secure value first, then the marker: a failure in between leaves the value unread.
            secure.write(key, value)
            storage.write(MARKER_KEY, "1")
        }
        // Drops the copy an earlier setup kept in plain storage.
        storage.write(key, null)
    }

    companion object {
        /** The keys kept in [secure]. The id goes with the hash so the two never disagree. */
        @JvmField val SECURE_KEYS = setOf("user_id", "user_hash", "user_token")
        private const val MARKER_KEY = "identity_in_secure_storage"
    }
}
