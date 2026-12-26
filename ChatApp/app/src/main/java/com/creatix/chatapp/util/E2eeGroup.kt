package com.creatix.chatapp.util

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * تشفير الجروبات المخصصة (تجريبي). مفتاح AES-256 لكل جروب (بنسخ مرقمة).
 * المفتاح بيتغلّف لكل عضو بمفتاحه العام وبيتخزن في custom_groups/{id}/keys/{uid}_{v}.
 * لما عضو يتشال بيتعمل مفتاح بنسخة جديدة للأعضاء الباقيين بس.
 *
 * شكل الرسالة القديم: encg<نسخة>:<iv+نص مشفر>
 * شكل الرسالة الجديد: encg2<نسخة>:<uid المرسل>:<مفتاحه العام>:<iv+نص مشفر>:<توقيعه>
 *
 * التوقيع في الشكل الجديد هو اللي بيثبت مين بعت الرسالة فعلاً، مش مجرد إنه عضو معاه مفتاح
 * الجروب. الأجهزة القديمة (والويب قبل التحديث) مش بتقرا الشكل الجديد، فبتشوفه مقفول،
 * لكن الرسايل القديمة بتفضل تتقرا عادي عند الكل.
 */
object E2eeGroup {
    /** بادئة الشكل القديم */
    const val PREFIX = "encg"
    /** بادئة الشكل الجديد الموقّع */
    const val PREFIX2 = "encg2"
    private const val TAG = "E2eeGroup"
    private const val SIGN_CONTEXT = "rasl-g1"

    private val db get() = FirebaseFirestore.getInstance()
    private fun gk(gid: String, v: Int) = "gk_${gid}_$v"
    private fun latest(c: Context, gid: String) = E2ee.p(c).getInt("gkv_$gid", 0)
    internal fun cached(c: Context, gid: String, v: Int): ByteArray? =
        SecureStore.get(E2ee.p(c), gk(gid, v))?.let { E2ee.unb64(it) }

    private fun store(c: Context, gid: String, v: Int, k: ByteArray) {
        SecureStore.put(E2ee.p(c), gk(gid, v), E2ee.b64(k))
        E2ee.p(c).edit().putInt("gkv_$gid", maxOf(v, latest(c, gid))).apply()
    }

    private fun wrap(c: Context, memberPub: String, k: ByteArray): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, E2ee.aesKey(c, memberPub), GCMParameterSpec(128, iv)) }
        return E2ee.myPub(c) + ":" + E2ee.b64(iv + ci.doFinal(k))
    }

    private fun unwrap(c: Context, w: String): ByteArray? = try {
        val i = w.indexOf(':'); val raw = E2ee.unb64(w.substring(i + 1))
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, E2ee.aesKey(c, w.substring(0, i)), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        }
        ci.doFinal(raw.copyOfRange(12, raw.size))
    } catch (e: Exception) { null }

    /** بيجيب كل نسخ المفتاح اللي متغلفة ليا ويخزنها على الجهاز */
    suspend fun fetchKeys(c: Context, gid: String) {
        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!E2ee.enabled(c)) return
        try {
            val snap = db.collection("custom_groups").document(gid).collection("keys").whereEqualTo("uid", me).get().await()
            snap.documents.forEach { d ->
                val v = d.getLong("v")?.toInt() ?: return@forEach
                if (cached(c, gid, v) != null) return@forEach
                val w = d.getString("wrapped") ?: return@forEach
                unwrap(c, w)?.let { store(c, gid, v, it) }
            }
        } catch (e: Exception) { e.printStackTrace() }
    }

    private suspend fun writeFor(c: Context, gid: String, v: Int, k: ByteArray, uids: List<String>) {
        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return
        uids.forEach { u ->
            val pub = if (u == me) E2ee.myPub(c) else E2ee.peerPub(c, u)
            if (pub != null) {
                db.collection("custom_groups").document(gid).collection("keys").document("${u}_$v")
                    .set(mapOf("uid" to u, "v" to v, "wrapped" to wrap(c, pub, k), "by" to me)).await()
            }
        }
    }

    /** بيرجّع (نسخة، مفتاح) للتشفير، أو null لو مفيش مفتاح ومش أنا مشرف (الرسالة هتتبعت عادي) */
    suspend fun prepareSend(c: Context, gid: String): Pair<Int, ByteArray>? {
        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        if (!E2ee.enabled(c)) return null
        return try {
            fetchKeys(c, gid)
            val g = db.collection("custom_groups").document(gid).get().await()
            val owner = g.getString("ownerId") ?: ""
            @Suppress("UNCHECKED_CAST") val admins = (g.get("adminIds") as? List<String>) ?: emptyList()
            @Suppress("UNCHECKED_CAST") val members = (g.get("memberIds") as? List<String>) ?: emptyList()
            val isAdmin = me == owner || me in admins
            var v = latest(c, gid)
            if (v == 0) {
                if (!isAdmin) return null
                v = 1
                val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
                writeFor(c, gid, v, k, members)
                store(c, gid, v, k)
            } else if (isAdmin) {
                // أي عضو جديد ملوش مفتاح: المشرف بيغلّف له النسخة الحالية
                val have = db.collection("custom_groups").document(gid).collection("keys").whereEqualTo("v", v).get().await()
                    .documents.mapNotNull { it.getString("uid") }.toSet()
                val k = cached(c, gid, v)
                if (k != null) writeFor(c, gid, v, k, members.filter { it !in have })
            }
            val k = cached(c, gid, v) ?: return null
            v to k
        } catch (e: Exception) { e.printStackTrace(); null }
    }

    /** بعد ما صاحب الجروب يشيل عضو: نسخة مفتاح جديدة للأعضاء الباقيين */
    suspend fun rotate(c: Context, gid: String) {
        if (!E2ee.enabled(c)) return
        try {
            fetchKeys(c, gid)
            val v0 = latest(c, gid)
            if (v0 == 0) return
            val members = (db.collection("custom_groups").document(gid).get().await().get("memberIds") as? List<*>)?.filterIsInstance<String>() ?: return
            val v = v0 + 1
            val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
            writeFor(c, gid, v, k, members)
            store(c, gid, v, k)
        } catch (e: Exception) { e.printStackTrace() }
    }

    private fun seal(k: ByteArray, plain: String): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv)) }
        return iv + ci.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    private fun open(k: ByteArray, raw: ByteArray): ByteArray {
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, raw.copyOfRange(0, 12))) }
        return ci.doFinal(raw.copyOfRange(12, raw.size))
    }

    private fun signInput(gid: String, v: Int, body: String): ByteArray =
        "$SIGN_CONTEXT|$gid|$v|$body".toByteArray(Charsets.UTF_8)

    /** الرسالة القديمة (من غير توقيع) — بتتبعت بس لو التوقيع مش متاح */
    fun encrypt(v: Int, k: ByteArray, plain: String): String = "$PREFIX$v:" + E2ee.b64(seal(k, plain))

    /** الرسالة الموقّعة: بيثبت مين المرسل حتى لو السيرفر أو حد تاني حاول يغيّر الرسالة */
    fun encryptSigned(c: Context, gid: String, v: Int, k: ByteArray, plain: String): String {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val pub = E2ee.myPub(c)
        if (uid.isNullOrBlank() || pub == null) return encrypt(v, k, plain)
        val body = E2ee.b64(seal(k, plain))
        val sig = E2ee.signB64(c, signInput(gid, v, body))
        if (sig == null) {
            Log.w(TAG, "signing unavailable, sending unsigned group message")
            return encrypt(v, k, plain)
        }
        return "$PREFIX2$v:$uid:$pub:$body:$sig"
    }

    /** أول مرة نشوف مفتاح عضو: بنحفظه. لو اتغير بعد كده بنسجّل تحذير. */
    private fun noteSenderKey(c: Context, uid: String, pub: String) {
        val prefs = E2ee.p(c)
        val known = prefs.getString("gpub_$uid", null)
        if (known == null) prefs.edit().putString("gpub_$uid", pub).apply()
        else if (known != pub) Log.w(TAG, "identity key changed for member $uid")
    }

    fun decrypt(gid: String, text: String): String {
        if (!text.startsWith(PREFIX)) return text
        val c = E2ee.appContext ?: return E2ee.LOCKED_TEXT
        if (text.startsWith(PREFIX2)) return decryptSigned(c, gid, text)
        return try {
            val i = text.indexOf(':')
            val v = text.substring(PREFIX.length, i).toInt()
            val k = cached(c, gid, v) ?: return E2ee.LOCKED_TEXT
            String(open(k, E2ee.unb64(text.substring(i + 1))), Charsets.UTF_8)
        } catch (e: Exception) { E2ee.LOCKED_TEXT }
    }

    private fun decryptSigned(c: Context, gid: String, text: String): String {
        return try {
        val parts = text.substring(PREFIX2.length).split(":")
        if (parts.size != 5) return E2ee.LOCKED_TEXT
        val v = parts[0].toIntOrNull() ?: return E2ee.LOCKED_TEXT
        val sender = parts[1]
        val pub = parts[2]
        val body = parts[3]
        val sig = parts[4]
        if (!E2ee.verifyB64(pub, signInput(gid, v, body), sig)) {
            Log.w(TAG, "group message signature check failed (sender=$sender)")
            return E2ee.LOCKED_TEXT
        }
        noteSenderKey(c, sender, pub)
        val k = cached(c, gid, v) ?: return E2ee.LOCKED_TEXT
        String(open(k, E2ee.unb64(body)), Charsets.UTF_8)
        } catch (e: Exception) { E2ee.LOCKED_TEXT }
    }

    /** للإشعار: topic بيكون cg_<id> */
    fun decryptForTopic(topic: String, text: String): String =
        if (text.startsWith(PREFIX) && topic.startsWith("cg_")) decrypt(topic.removePrefix("cg_"), text) else text
}
