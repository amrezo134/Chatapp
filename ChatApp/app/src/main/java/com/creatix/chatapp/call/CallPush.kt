package com.creatix.chatapp.call

import android.content.Context
import com.creatix.chatapp.R
import com.creatix.chatapp.services.FcmPushSender

/**
 * رسايل الإشارات بين الجهازين (رن / رفض / إنهاء) — كلها FCM data،
 * عشان ما نحتاجش أي سيرفر ولا أي تغيير في قواعد Firestore.
 */
object CallPush {
    const val TYPE_CALL = "call"
    const val TYPE_DECLINE = "call_decline"
    const val TYPE_END = "call_end"
    const val TYPE_CANCEL = "call_cancel"

    suspend fun send(context: Context, targetToken: String, data: Map<String, String>) {
        if (targetToken.isBlank()) return
        FcmPushSender.sendData(
            context = context,
            projectId = context.getString(R.string.project_id),
            targetToken = targetToken,
            data = data
        )
    }
}
