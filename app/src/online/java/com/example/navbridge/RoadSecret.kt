package com.example.navbridge

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Only the sealed setting is kept in InfoSettings. Unseal on the traffic worker at request time.
internal val RoadSecret = TrafficKeyStore("navbridge.traffic.aes")

internal class TrafficKeyStore(private val alias: String) {
    private val STORE = "AndroidKeyStore"
    private val TRANSFORMATION = "AES/GCM/NoPadding"
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun cipher(): Cipher {
        // Some Android releases register the Keystore cipher separately from the key generator.
        // init() selects the platform implementation that accepts the non-exportable Keystore key.
        return try { Cipher.getInstance(TRANSFORMATION, STORE) }
        catch (_: java.security.NoSuchAlgorithmException) { Cipher.getInstance(TRANSFORMATION) }
    }

    @Synchronized fun seal(value: String): String {
        require(value.length in 1..512 && value.none { it.isISOControl() })
        val secret = store().getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, STORE
        ).apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
        val aes = cipher().apply { init(Cipher.ENCRYPT_MODE, secret) }
        val bytes = value.toByteArray(Charsets.UTF_8)
        return try {
            check(aes.iv.size == 12)
            Base64.getEncoder().encodeToString(aes.iv + aes.doFinal(bytes))
        } finally { bytes.fill(0) }
    }

    @Synchronized fun open(sealed: String): String {
        require(sealed.length in 40..4096)
        val payload = Base64.getDecoder().decode(sealed)
        require(payload.size > 28)
        val secret = store().getKey(alias, null) as SecretKey
        val aes = cipher().apply {
            init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, payload, 0, 12))
        }
        val bytes = aes.doFinal(payload, 12, payload.size - 12)
        return try { String(bytes, Charsets.UTF_8) } finally { bytes.fill(0) }
    }

    @Synchronized fun delete() = store().deleteEntry(alias)
}
