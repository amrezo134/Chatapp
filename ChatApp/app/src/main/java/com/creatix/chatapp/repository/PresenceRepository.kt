package com.creatix.chatapp.repository

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * "متصل الآن" الحقيقي على Realtime Database، لكل جهاز لوحده.
 *
 * ليه مش Firestore: Firestore معندهوش أي طريقة تخلي السيرفر يعرف إن الاتصال اتقطع فجأة
 * (قفل بالقوة / النت راح / الجهاز اطفي)، فالعلم بيفضل "متصل" للأبد. RTDB عندها onDisconnect
 * اللي بتشتغل من على السيرفر.
 *
 * وليه لكل جهاز: الحساب ممكن يكون مفتوح على أكتر من تليفون. كل جهاز بيكتب تحت
 * status/{uid}/{deviceId}، والحساب بيبقى متصل لو فيه جهاز واحد على الأقل لسه بيبعت
 * نبضة (heartbeat). أي جهاز بيسكت أكتر من [STALE_MS] بيتحسب فاصل، حتى لو اتقفل بالعافية
 * أو البطارية خلصت أو اتطفي خالص.
 */
class PresenceRepository {

    companion object {
        /** بعد قد إيه من غير نبضة، الجهاز بيتحسب فاصل (دقيقتين) */
        const val STALE_MS = 120_000L
        /** كل قد إيه الجهاز بيبعت نبضة (٤٥ ثانية) */
        private const val BEAT_MS = 45_000L

        /** بيتظبط من Application — بنحتاجه عشان نحفظ معرّف الجهاز */
        @Volatile var appContext: Context? = null
    }

    /** حالة حساب واحد: متصل؟ وآخر وقت حقيقي كان فيه متصل */
    data class Presence(val online: Boolean, val lastSeen: Long)

    private val auth = FirebaseAuth.getInstance()
    private val rtdb = FirebaseDatabase.getInstance()
    private var connectedListener: ValueEventListener? = null
    private var heartbeatRef: DatabaseReference? = null
    private var heartbeatTask: Runnable? = null
    private var heartbeatHandler: android.os.Handler? = null

    /** معرّف ثابت لهذا التثبيت على هذا الجهاز (مش بيتغير) */
    private fun deviceId(): String {
        val ctx = appContext ?: return "unknown"
        val prefs = ctx.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.getString("device_id", null)?.let { return it }
        val id = UUID.randomUUID().toString().take(12)
        prefs.edit().putString("device_id", id).apply()
        return id
    }

    private fun deviceRef(uid: String): DatabaseReference =
        rtdb.getReference("status").child(uid).child(deviceId())

    /**
     * بتتنادى كل ما التطبيق يرجع للمقدمة (أو بعد تسجيل الدخول).
     * بتسجّل onDisconnect على السيرفر، وبتكتب "متصل" مع نبضة متكررة.
     */
    fun goOnline() {
        val uid = auth.currentUser?.uid ?: return
        val myRef = deviceRef(uid)
        val connectedRef = rtdb.getReference(".info/connected")

        connectedListener?.let { connectedRef.removeEventListener(it) }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val isConnected = snapshot.getValue(Boolean::class.java) ?: false
                if (isConnected) {
                    // شبكة أمان من على السيرفر: لو الاتصال اتقطع في أي لحظة، السيرفر نفسه بيكتب فاصل
                    myRef.onDisconnect().setValue(
                        mapOf("state" to "offline", "last_changed" to ServerValue.TIMESTAMP)
                    )
                    myRef.setValue(
                        mapOf("state" to "online", "last_changed" to ServerValue.TIMESTAMP)
                    )
                    startHeartbeat(myRef)
                } else {
                    stopHeartbeat()
                }
            }
            override fun onCancelled(error: DatabaseError) { /* تجاهل */ }
        }
        connectedListener = listener
        connectedRef.addValueEventListener(listener)
    }

    /** نبضة كل ٤٥ ثانية: تثبت إن الجهاز لسه عايش ومتصل فعلاً */
    private fun startHeartbeat(ref: DatabaseReference) {
        stopHeartbeat()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val task = object : Runnable {
            override fun run() {
                try {
                    ref.setValue(mapOf("state" to "online", "last_changed" to ServerValue.TIMESTAMP))
                } catch (_: Exception) { }
                handler.postDelayed(this, BEAT_MS)
            }
        }
        handler.postDelayed(task, BEAT_MS)
        heartbeatHandler = handler
        heartbeatTask = task
        heartbeatRef = ref
    }

    private fun stopHeartbeat() {
        heartbeatTask?.let { heartbeatHandler?.removeCallbacks(it) }
        heartbeatTask = null
        heartbeatHandler = null
        heartbeatRef = null
    }

    /** التطبيق راح للخلفية أو المستخدم خرج: بنقفل الجهاز ده بس */
    fun goOffline() {
        val uid = auth.currentUser?.uid ?: return
        stopHeartbeat()
        try {
            deviceRef(uid).setValue(
                mapOf("state" to "offline", "last_changed" to ServerValue.TIMESTAMP)
            )
        } catch (_: Exception) { }
    }

    /** جهاز واحد متصل؟ لازم النبضة تكون جديدة، وإلا يبقى فاصل */
    private fun isFresh(node: DataSnapshot): Boolean {
        val state = node.child("state").getValue(String::class.java)
        val at = node.child("last_changed").getValue(Long::class.java) ?: 0L
        return state == "online" && at > 0 && System.currentTimeMillis() - at < STALE_MS
    }

    /** بيراقب كل الحسابات: uid -> متصل ولا لأ (أي جهاز منهم لسه بيبعت) */
    fun observeAllPresence(): Flow<Map<String, Boolean>> = callbackFlow {
        val ref = rtdb.getReference("status")
        var last: DataSnapshot? = null

        fun compute(snap: DataSnapshot?): Map<String, Boolean> {
            val map = mutableMapOf<String, Boolean>()
            snap?.children?.forEach { user ->
                val uid = user.key ?: return@forEach
                map[uid] = user.children.any { isFresh(it) }
            }
            return map
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                last = snapshot
                trySend(compute(snapshot))
            }
            override fun onCancelled(error: DatabaseError) { close(error.toException()) }
        }
        ref.addValueEventListener(listener)
        // النبضات بتبطل لما جهاز يموت من غير وداع، فبنعيد الحساب كل نص دقيقة
        val ticker = launch {
            while (isActive) {
                delay(30_000)
                trySend(compute(last))
            }
        }
        awaitClose { ref.removeEventListener(listener); ticker.cancel() }
    }

    /** بيراقب حساب واحد: متصل؟ وإمتى آخر مرة كان متصل فعلاً */
    fun observePresence(uid: String): Flow<Presence> = callbackFlow {
        val ref = rtdb.getReference("status").child(uid)
        var last: DataSnapshot? = null

        fun compute(snap: DataSnapshot?): Presence {
            var online = false
            var lastSeen = 0L
            snap?.children?.forEach { dev ->
                val at = dev.child("last_changed").getValue(Long::class.java) ?: 0L
                if (isFresh(dev)) online = true
                if (at > lastSeen) lastSeen = at
            }
            return Presence(online, if (online) System.currentTimeMillis() else lastSeen)
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                last = snapshot
                trySend(compute(snapshot))
            }
            override fun onCancelled(error: DatabaseError) { close(error.toException()) }
        }
        ref.addValueEventListener(listener)
        val ticker = launch {
            while (isActive) {
                delay(30_000)
                trySend(compute(last))
            }
        }
        awaitClose { ref.removeEventListener(listener); ticker.cancel() }
    }
}
