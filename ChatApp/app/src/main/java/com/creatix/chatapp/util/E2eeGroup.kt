package com.creatix.chatapp.util

import android.content.Context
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
 * شكل الرسالة: encg<نسخة>:<iv+نص مشفر>
 */
object E2eeGroup {
    const val PREFIX = "encg"
    private val db get() = FirebaseFirestore.getInstance()
    private fun gk(gid: String, v: Int) = "gk_${gid}_$v"
    private fun latest(c: Context, gid: String) = E2ee.p(c).getInt("gkv_$gid", 0)
    internal fun cached(c: Context, gid: String, v: Int): ByteArray? = E2ee.p(c).getString(gk(gid, v), null)?.let { E2ee.unb64(it) }
    private fun store(c: Context, gid: String, v: Int, k: ByteArray) {
        E2ee.p(c).edit().putString(gk(gid, v), E2ee.b64(k)).putInt("gkv_$gid", maxOf(v, latest(c, gid))).apply()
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

    fun encrypt(v: Int, k: ByteArray, plain: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv)) }
        return "$PREFIX$v:" + E2ee.b64(iv + ci.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    fun decrypt(gid: String, text: String): String {
        if (!text.startsWith(PREFIX)) return text
        val c = E2ee.appContext ?: return E2ee.LOCKED_TEXT
        return try {
            val i = text.indexOf(':')
            val v = text.substring(PREFIX.length, i).toInt()
            val k = cached(c, gid, v) ?: return E2ee.LOCKED_TEXT
            val raw = E2ee.unb64(text.substring(i + 1))
            val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, raw.copyOfRange(0, 12))) }
            String(ci.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
        } catch (e: Exception) { E2ee.LOCKED_TEXT }
    }

    /** للإشعار: topic بيكون cg_<id> */
    fun decryptForTopic(topic: String, text: String): String =
        if (text.startsWith(PREFIX) && topic.startsWith("cg_")) decrypt(topic.removePrefix("cg_"), text) else text
}
