package com.orion.voicelab.tts

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Fish Audio API key encrypted at rest with an Android Keystore AES-GCM key. */
object FishAudioCredentialStore {
    private const val PREFS = "orion_fish_audio_settings"
    private const val ENCRYPTED_KEY = "api_key_encrypted_v1"
    private const val KEY_ALIAS = "orion.fish.audio.api.wrap.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val MAX_KEY_CHARS = 4_096
    private val lock = Any()

    fun isConfigured(context: Context): Boolean = read(context).getOrDefault("").isNotBlank()

    fun read(context: Context): Result<String> = runCatching { synchronized(lock) {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(ENCRYPTED_KEY, null) ?: return@synchronized ""
        val key = loadKey() ?: error("No existe la clave Android Keystore para descifrar la API key de Fish Audio. Vuelve a introducirla.")
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        require(payload.size > 28) { "La API key cifrada de Fish Audio está dañada." }
        val iv = payload.copyOfRange(0, 12)
        val ciphertext = payload.copyOfRange(12, payload.size)
        val token = Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(doFinal(ciphertext), Charsets.UTF_8)
        }
        validate(token)
        token
    } }

    fun save(context: Context, apiKey: String): Result<Unit> = runCatching { synchronized(lock) {
        validate(apiKey)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (apiKey.isBlank()) {
            check(prefs.edit().remove(ENCRYPTED_KEY).commit()) { "No se pudo eliminar la API key de Fish Audio." }
        } else {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, loadOrCreateKey())
            val payload = cipher.iv + cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
            val encoded = Base64.encodeToString(payload, Base64.NO_WRAP)
            check(prefs.edit().putString(ENCRYPTED_KEY, encoded).commit()) { "No se pudo guardar la API key cifrada." }
        }
    } }

    private fun validate(value: String) {
        require(value.length <= MAX_KEY_CHARS && value.none { Character.isISOControl(it) }) {
            "La API key contiene caracteres no permitidos o supera el límite."
        }
    }

    private fun loadKey(): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun loadOrCreateKey(): SecretKey {
        loadKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
