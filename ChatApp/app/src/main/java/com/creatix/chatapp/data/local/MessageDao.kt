package com.creatix.chatapp.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** آخر رسالة في كل محادثة — عشان قائمة الشات تعرض معاينة ووقت */
data class LastMessageRow(
    val chatKey: String,
    val text: String,
    val timestamp: Long,
    val senderId: String,
    val fileType: String
)

@Dao
abstract class MessageDao {

    /** آخر رسالة في كل محادثة من الكاش المحلي */
    @Query(
        "SELECT chatKey, text, timestamp, senderId, fileType FROM cached_messages " +
            "WHERE COALESCE(NULLIF(serverTimestampMillis, 0), timestamp) = (" +
            "SELECT MAX(COALESCE(NULLIF(m.serverTimestampMillis, 0), m.timestamp)) " +
            "FROM cached_messages m WHERE m.chatKey = cached_messages.chatKey)"
    )
    abstract fun observeLastPerChat(): Flow<List<LastMessageRow>>

    /**
     * الرسايل مرتبة بمفتاح السيرفر لو موجود (serverTimestampMillis)، وإلا بوقت التليفون —
     * كده الرسايل القديمة والـ pending بتترتب صح جنب الجديدة، والـ UI بيقرا منها هي بس
     */
    @Query(
        "SELECT * FROM cached_messages WHERE chatKey = :chatKey " +
            "ORDER BY CASE WHEN serverTimestampMillis > 0 THEN serverTimestampMillis ELSE timestamp END ASC, id ASC"
    )
    abstract fun observe(chatKey: String): Flow<List<MessageEntity>>

    @Query("UPDATE cached_messages SET fileUrl = :url WHERE chatKey = :chatKey AND id = :id")
    abstract suspend fun updateFileUrl(chatKey: String, id: String, url: String)

    @Query("SELECT COUNT(*) FROM cached_messages")
    abstract suspend fun count(): Int

    /** كل الرسايل المتخزنة محليًا — بتستخدمها النسخة الاحتياطية على Google Drive */
    @Query("SELECT * FROM cached_messages")
    abstract suspend fun getAll(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("DELETE FROM cached_messages WHERE chatKey = :chatKey AND pending = 0")
    abstract suspend fun deleteSynced(chatKey: String)

    @Query("DELETE FROM cached_messages WHERE chatKey = :chatKey AND id = :id AND pending = 1")
    abstract suspend fun deletePending(chatKey: String, id: String)

    @Query("UPDATE cached_messages SET pending = 0 WHERE chatKey = :chatKey AND id = :id")
    abstract suspend fun markSynced(chatKey: String, id: String)

    /** بيعلّم الرسايل المتزامنة اللي اختفت من لقطة السيرفر إنها بقت محلية بس (اتمسحت من السيرفر بعد الاستلام) */
    @Query("UPDATE cached_messages SET serverPruned = 1 WHERE chatKey = :chatKey AND pending = 0 AND id NOT IN (:ids)")
    abstract suspend fun markMissingPruned(chatKey: String, ids: List<String>)

    @Query("UPDATE cached_messages SET serverPruned = 1 WHERE chatKey = :chatKey AND pending = 0")
    abstract suspend fun markAllSyncedPruned(chatKey: String)

    /** رسالة واحدة اتمسحت من السيرفر (بعد الاستلام) — بنعلّمها محلية بس بدل ما نمسحها من الكاش */
    @Query("UPDATE cached_messages SET serverPruned = 1 WHERE chatKey = :chatKey AND id = :id AND pending = 0")
    abstract suspend fun markPruned(chatKey: String, id: String)

    /** حذف رسالة واحدة من الكاش (لما وضع الحذف بعد الاستلام مش مفعّل) */
    @Query("DELETE FROM cached_messages WHERE chatKey = :chatKey AND id = :id")
    abstract suspend fun deleteById(chatKey: String, id: String)

    /**
     * بيستبدل النسخة المتزامنة من الشات بلقطة Firestore، من غير ما يمسح الرسايل اللي لسه pending.
     * keepMissing = true (وضع "الحذف بعد الاستلام"): الرسايل اللي مش في اللقطة مش بتتمسح من الكاش،
     * بتتعلّم serverPruned = 1 لأنها اتمسحت من السيرفر بعد ما اتخزنت عندنا — الكاش المحلي هو النسخة الباقية.
     */
    @Transaction
    open suspend fun replaceSynced(chatKey: String, messages: List<MessageEntity>, keepMissing: Boolean = false) {
        if (keepMissing) {
            upsertAll(messages)
            if (messages.isEmpty()) markAllSyncedPruned(chatKey)
            else markMissingPruned(chatKey, messages.map { it.id })
        } else {
            deleteSynced(chatKey)
            upsertAll(messages)
        }
    }
}
