package com.deradoesstuff.wanderlens.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Session storage: the bearer token and the account identity, encrypted with an
 * Android-Keystore-held AES-256-GCM key.
 *
 * Deliberately *not* Room, DataStore or SharedPreferences: a database backup, a file
 * copy or a `run-as` dump must not yield a usable token. The key material never leaves
 * the Keystore, so the file on disk is useless without the device's hardware key.
 *
 * The file lives in app-private `files/` and the manifest keeps `allowBackup="false"`.
 * Losing the key (device PIN reset, uninstall) simply means signing in again.
 */
class TokenVault(private val context: Context) : SessionStorage {

    private val file: File get() = File(context.filesDir, FILE_NAME)

    /**
     * Persist the session. Returns false when the Keystore cannot be used — the caller
     * must then treat the session as memory-only rather than writing plaintext.
     */
    override fun store(payload: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        // IV first: GCM needs it to decrypt, and it is not secret.
        val blob = Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
        file.parentFile?.mkdirs()
        file.writeText(blob)
        true
    }.getOrDefault(false)

    /** The stored session, or null when absent, corrupt or undecryptable. */
    override fun load(): String? = runCatching {
        if (!file.exists()) return null
        val blob = Base64.decode(file.readText(), Base64.NO_WRAP)
        if (blob.size <= IV_BYTES) return null
        val iv = blob.copyOfRange(0, IV_BYTES)
        val ciphertext = blob.copyOfRange(IV_BYTES, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()

    override fun clear() {
        runCatching { file.delete() }
        // The key is dropped too: an old blob must not become readable again.
        runCatching { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private fun secretKey(): SecretKey {
        keyStore().getEntry(KEY_ALIAS, null)?.let { entry ->
            val existing = (entry as? KeyStore.SecretKeyEntry)?.secretKey
            if (existing != null) return existing
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // No user-authentication prompt: the backend session is already short-lived
                // and this is a local convenience, not a credential vault for payments.
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(PROVIDER).apply { load(null) }

    companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "wanderlens_session_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FILE_NAME = "session.bin"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
