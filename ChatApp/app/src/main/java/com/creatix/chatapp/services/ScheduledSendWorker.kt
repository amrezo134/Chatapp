package com.creatix.chatapp.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.repository.ChatRepository
import java.util.concurrent.TimeUnit

/** بيبعت رسالة نصية مجدولة في وقتها حتى لو التطبيق مقفول */
class ScheduledSendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sender = inputData.getString("s") ?: return Result.failure()
        val receiver = inputData.getString("r") ?: return Result.failure()
        val text = inputData.getString("t") ?: return Result.failure()
        return try {
            ChatDatabase.init(applicationContext)
            ChatRepository().sendMessage(applicationContext, sender, receiver, text)
            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("ScheduledSend", "failed", e)
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context, sender: String, receiver: String, text: String, delayMs: Long) {
            val req = OneTimeWorkRequestBuilder<ScheduledSendWorker>()
                .setInitialDelay(delayMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putString("s", sender).putString("r", receiver).putString("t", text).build())
                .build()
            WorkManager.getInstance(context.applicationContext).enqueue(req)
        }
    }
}
