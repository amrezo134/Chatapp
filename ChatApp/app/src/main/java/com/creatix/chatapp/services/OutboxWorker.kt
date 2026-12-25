package com.creatix.chatapp.services

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.repository.ChatRepository
import java.util.concurrent.TimeUnit

/** بيرفع المرفقات المحفوظة (صندوق الصادر) ويبعتها أول ما النت يرجع، حتى لو التطبيق اتقفل. */
class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ChatDatabase.init(applicationContext)
        val done = try {
            ChatRepository().processOutbox(applicationContext)
        } catch (e: Exception) {
            android.util.Log.e("OutboxWorker", "failed", e)
            false
        }
        return if (done) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "chat_outbox"

        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}
