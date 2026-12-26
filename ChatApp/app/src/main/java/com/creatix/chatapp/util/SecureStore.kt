package com.creatix.chatapp.util

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * الأسرار بتتخزن على الجهاز مشفّرة بمفتاح جوه Android Keystore.
 * المفتاح نفسه مبيخرجش من الـ Keystore أبداً ومبيتكتبش في أي ملف،
 * فلو حد سحب بيانات التطبيق من الجهاز مش هيلاقي المفتاح الخاص ولا مفاتيح الجروبات.
 *
 * الشكل المحفوظ: "k1:" + base64(IV + نص مشفر بـ AES-256-GCM).
 * أي قيمة من غير البادئة دي قديمة (اتخزنت نص عادي قبل التحديث): بتتقرا زي ما هي،
 * وبتتشفر أول مرة تتكتب تاني (وشوف [migrate]).
 *
 * لو الـ Keystore نفسه مش متاح (نادر جداً)، بنكمل بنص عادي زي الأول بدل ما التشفير يقف،
 * وبنسجّل ده في اللوج.
 */
object SecureStore {
    private const val TAG = "SecureStore"
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "rasl_e2ee_v1"
    private const val PREFIX = "k1:"
    private const val IV_LEN = 12

    @Volatile private var cached: SecretKey? = null

    private fun key(): SecretKey? {
        cached?.let { return it }
        return try {
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            val existing = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            val k = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
                init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }.generateKey()
            cached = k
            k
        } catch (e: Exception) {
            Log.e(TAG, "keystore key unavailable", e)
            null
        }
    }

    private fun enc(k: SecretKey, plain: String): String {
        val iv = ByteArray(IV_LEN).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv)) }
        return PREFIX + Base64.encodeToString(iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun dec(k: SecretKey, stored: String): String? = try {
        val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, raw.copyOfRange(0, IV_LEN))) }
        String(c.doFinal(raw.copyOfRange(IV_LEN, raw.size)), Charsets.UTF_8)
    } catch (e: Exception) {
        Log.e(TAG, "secret decrypt failed", e)
        null
    }

    fun put(prefs: SharedPreferences, name: String, value: String) {
        val k = key()
        if (k == null) {
            prefs.edit().putString(name, value).apply()
            return
        }
        prefs.edit().putString(name, enc(k, value)).apply()
    }

    /** null يعني إما مفيش قيمة، أو موجودة ومش قادرين نفكها (مفتاح الـ Keystore ضاع) */
    fun get(prefs: SharedPreferences, name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        if (!stored.startsWith(PREFIX)) return stored
        val k = key() ?: return null
        return dec(k, stored)
    }

    /** القيمة موجودة أصلاً؟ (حتى لو مش قادرين نفكها) */
    fun has(prefs: SharedPreferences, name: String): Boolean = prefs.contains(name)

    fun remove(prefs: SharedPreferences, name: String) {
        prefs.edit().remove(name).apply()
    }

    /** بيشفّر أي سر قديم اتخزن نص عادي: المفتاح الخاص (priv) ومفاتيح الجروبات (gk_*) */
    fun migrate(prefs: SharedPreferences) {
        val k = key() ?: return
        val edit = prefs.edit()
        var changed = false
        prefs.all.forEach { (name, v) ->
            val isSecret = name == "priv" || name.startsWith("gk_")
            if (isSecret && v is String && v.isNotEmpty() && !v.startsWith(PREFIX)) {
                edit.putString(name, enc(k, v))
                changed = true
            }
        }
        if (changed) edit.apply()
    }
}
