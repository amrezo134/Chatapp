package com.creatix.chatapp.repository

import com.creatix.chatapp.util.friendlyError

import com.creatix.chatapp.data.ChatUser
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

class AuthRepository {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    val currentUser get() = auth.currentUser

    fun isLoggedIn(): Boolean = auth.currentUser != null

    /** تسجيل الدخول بايميل وباسورد */
    suspend fun login(email: String, password: String): Result<Unit> {
        return try {
            auth.signInWithEmailAndPassword(email, password).await()
            setOnlineStatus(true)
            saveFcmToken()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** تسجيل حساب جديد + حفظ بيانات المستخدم في Firestore */
    suspend fun register(
        email: String,
        password: String,
        displayName: String,
        photoUrl: String = "",
        bio: String = ""
    ): Result<Unit> {
        return try {
            val result = auth.createUserWithEmailAndPassword(email, password).await()
            val uid = result.user?.uid ?: throw Exception(I18n.s(R.string.couldnt_create_account))

            val newUser = ChatUser(
                uid = uid,
                displayName = displayName,
                email = email,
                photoUrl = photoUrl,
                bio = bio,
                online = true,
                lastSeen = System.currentTimeMillis(),
                counted = true
            )
            // مستند المستخدم + عدّاد الأعضاء (meta/stats) في عملية واحدة
            val statsRef = db.collection("meta").document("stats")
            val statsExists = try { statsRef.get().await().exists() } catch (e: Exception) { true }
            val batch = db.batch()
            batch.set(db.collection("users").document(uid), newUser)
            if (statsExists) {
                batch.update(statsRef, "users", com.google.firebase.firestore.FieldValue.increment(1))
            } else {
                batch.set(statsRef, mapOf("users" to 5L)) // 4 مستخدمين قدام + أنا
            }
            try {
                batch.commit().await()
            } catch (e: Exception) {
                // لو العدّاد فشل لأي سبب، التسجيل نفسه لازم يكمل
                db.collection("users").document(uid).set(newUser.copy(counted = false)).await()
            }
            saveFcmToken()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** يجيب توكن الجهاز الحالي ويخزنه في مستند المستخدم عشان السيرفر يقدر يبعتله إشعارات */
    private suspend fun saveFcmToken() {
        val uid = auth.currentUser?.uid ?: return
        try {
            val token = com.google.firebase.messaging.FirebaseMessaging.getInstance().token.await()
            db.collection("users").document(uid).update("fcmToken", token).await()
        } catch (_: Exception) {
            // لو فشل، مش مشكلة كبيرة - هيتحدث تاني مع onNewToken
        }
    }

    /**
     * حذف الحساب نهائيًا: إعادة تأكيد الباسورد، بعدين (في عملية واحدة) نمسح مستند المستخدم وصداقاته،
     * نسجّل علامة deleted/{uid} وننقص عدّاد الأعضاء 1، وأخيرًا نمسح حساب الدخول نفسه.
     * اليوزرنيم بيفضل محجوز. الرسايل المحفوظة على التليفون بتتمسح.
     */
    suspend fun deleteAccount(password: String): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(Exception(I18n.s(R.string.not_signed_in)))
        val email = user.email ?: return Result.failure(Exception(I18n.s(R.string.account_has_no_email)))
        return try {
            user.reauthenticate(com.google.firebase.auth.EmailAuthProvider.getCredential(email, password)).await()
            val uid = user.uid
            val userRef = db.collection("users").document(uid)
            val friends = userRef.collection("friends").get().await().documents.map { it.id }
            val batch = db.batch()
            friends.forEach { f ->
                batch.delete(userRef.collection("friends").document(f))
                batch.delete(db.collection("users").document(f).collection("friends").document(uid))
            }
            batch.set(db.collection("deleted").document(uid), mapOf("at" to System.currentTimeMillis()))
            batch.update(db.collection("meta").document("stats"), "users", com.google.firebase.firestore.FieldValue.increment(-1))
            batch.delete(userRef)
            batch.commit().await()
            user.delete().await()
            com.creatix.chatapp.data.local.ChatDatabase.clearAsync()
            Result.success(Unit)
        } catch (e: com.google.firebase.auth.FirebaseAuthInvalidCredentialsException) {
            Result.failure(Exception(I18n.s(R.string.wrong_password)))
        } catch (e: Exception) {
            Result.failure(Exception(I18n.s(R.string.couldnt_delete_account, friendlyError(e, I18n.s(R.string.try_again_2)))))
        }
    }

    fun logout() {
        setOnlineStatus(false)
        auth.signOut()
        com.creatix.chatapp.data.local.ChatDatabase.clearAsync()
    }

    /** يراقب حالة تسجيل الدخول أول ما التطبيق يفتح (onAuthStateChanged) */
    fun observeAuthState(onChange: (Boolean) -> Unit) {
        auth.addAuthStateListener { firebaseAuth ->
            onChange(firebaseAuth.currentUser != null)
        }
    }

    private fun setOnlineStatus(online: Boolean) {
        val uid = auth.currentUser?.uid ?: return
        db.collection("users").document(uid)
            .update(mapOf("online" to online, "lastSeen" to System.currentTimeMillis()))
    }
}
