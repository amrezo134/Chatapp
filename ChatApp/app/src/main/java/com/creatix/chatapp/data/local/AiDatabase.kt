package com.creatix.chatapp.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * تاريخ محادثات المساعد الذكي، محفوظ على التليفون بس (SQLite عن طريق Room) في قاعدة منفصلة
 * (ai_chat.db) عن كاش رسايل الشات، عشان أي تعديل هنا ميقربش من الرسايل الحقيقية.
 * كل محادثة مرتبطة بـ ownerUid (حساب المستخدم)، فمستخدم تاني على نفس التليفون مش بيشوفها.
 * مفيش أي بيانات بتروح Firestore، يعني مفيش تكلفة ومفيش قواعد جديدة تتنشر.
 */
@Entity(tableName = "ai_conversations", indices = [Index(value = ["ownerUid", "updatedAt"])])
data class AiConversationEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val title: String,
    val titleGenerated: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "ai_messages", indices = [Index(value = ["conversationId", "timestamp"])])
data class AiMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val isFromUser: Boolean,
    val text: String,
    val isError: Boolean,
    val provider: String?,
    val timestamp: Long
)

@Dao
interface AiDao {
    @Query("SELECT * FROM ai_conversations WHERE ownerUid = :uid ORDER BY updatedAt DESC")
    fun observeConversations(uid: String): Flow<List<AiConversationEntity>>

    @Query("SELECT * FROM ai_messages WHERE conversationId = :cid ORDER BY timestamp ASC, id ASC")
    suspend fun getMessages(cid: String): List<AiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(c: AiConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(m: AiMessageEntity)

    // ---- للنسخ الاحتياطي على Drive (لمستخدم واحد بس) ----
    @Query("SELECT * FROM ai_conversations WHERE ownerUid = :uid")
    suspend fun getConversationsOf(uid: String): List<AiConversationEntity>

    @Query("SELECT m.* FROM ai_messages m INNER JOIN ai_conversations c ON c.id = m.conversationId WHERE c.ownerUid = :uid")
    suspend fun getMessagesOf(uid: String): List<AiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(list: List<AiConversationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(list: List<AiMessageEntity>)

    @Query("UPDATE ai_conversations SET title = :title, titleGenerated = :generated WHERE id = :id")
    suspend fun updateTitle(id: String, title: String, generated: Boolean)

    @Query("UPDATE ai_conversations SET updatedAt = :t WHERE id = :id")
    suspend fun touch(id: String, t: Long)

    @Query("DELETE FROM ai_messages WHERE conversationId = :cid")
    suspend fun deleteMessages(cid: String)

    /** حذف رسالة واحدة (محلي بس) */
    @Query("DELETE FROM ai_messages WHERE id = :id")
    suspend fun deleteMessage(id: String)

    @Query("DELETE FROM ai_conversations WHERE id = :id AND ownerUid = :uid")
    suspend fun deleteConversation(id: String, uid: String)
}

@Database(entities = [AiConversationEntity::class, AiMessageEntity::class], version = 1, exportSchema = false)
abstract class AiDatabase : RoomDatabase() {
    abstract fun aiDao(): AiDao

    companion object {
        @Volatile private var instance: AiDatabase? = null

        fun init(context: Context) {
            if (instance != null) return
            synchronized(this) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                        context.applicationContext,
                        AiDatabase::class.java,
                        "ai_chat.db"
                    ).build()
                }
            }
        }

        fun dao(): AiDao? = instance?.aiDao()
    }
}
