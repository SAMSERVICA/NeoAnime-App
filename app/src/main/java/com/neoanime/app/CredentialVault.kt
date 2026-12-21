package com.neoanime.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CredentialVault {
    private const val PREF_NAME = "kuro_cred_prefs"
    private const val KEY_ALIAS = "kuro_cred_aes_key"
    private const val K_REMEMBER = "remember_me"
    private const val K_EMAIL = "saved_email"
    private const val K_PASS_ENC = "saved_pass_enc"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val parts = encoded.split(":", limit = 2)
        if (parts.size != 2) return ""
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    fun save(ctx: Context, remember: Boolean, email: String, password: String) {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (!remember) {
            sp.edit()
                .putBoolean(K_REMEMBER, false)
                .remove(K_EMAIL)
                .remove(K_PASS_ENC)
                .apply()
            return
        }
        val enc = try { encrypt(password) } catch (_: Exception) { "" }
        sp.edit()
            .putBoolean(K_REMEMBER, true)
            .putString(K_EMAIL, email.trim())
            .putString(K_PASS_ENC, enc)
            .apply()
    }

    fun load(ctx: Context): Triple<Boolean, String, String> {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val rem = sp.getBoolean(K_REMEMBER, false)
        if (!rem) return Triple(false, "", "")
        val em = sp.getString(K_EMAIL, "") ?: ""
        val enc = sp.getString(K_PASS_ENC, "") ?: ""
        val pw = if (enc.isNotBlank()) {
            try { decrypt(enc) } catch (_: Exception) { "" }
        } else ""
        return Triple(true, em, pw)
    }
}
