package com.creatix.chatapp.services

import androidx.annotation.DrawableRes
import com.creatix.chatapp.R

/**
 * علامة نوع الإشعار: أيقونة مرسومة صغيرة بتقول نوع اللي وصل قبل ما تفتحه.
 * دي الحاجة الوحيدة في التطبيق اللي بيظهر فيها رمز جنب النص، وبتبقى أيقونة مرسومة مش إيموجي.
 */
object NotifType {
    const val TEXT = "text"
    const val IMAGE = "image"
    const val VIDEO = "video"
    const val VOICE = "audio"
    const val STICKER = "sticker"
    const val DOCUMENT = "document"
    const val CONTACT = "contact"
    const val CALL = "call"

    /**
     * أيقونة الإشعار الصغيرة: مارك رسل. النسختين (الفاتحة والغامقة) ليهم نفس الاسم
     * في drawable و drawable-night، فأندرويد بيختار النسخة اللي على ثيم الجهاز لوحده
     * من غير أي كود هنا.
     */
    @DrawableRes
    fun smallIcon(kind: String): Int = R.drawable.ic_rasl_notification

    /** أيقونة النوع، لسه مستخدمة في مكان الإشعار الواسع (large icon) لو احتجناها */
    @DrawableRes
    fun typeIcon(kind: String): Int = when (kind) {
        IMAGE -> R.drawable.ic_app_image
        VIDEO -> R.drawable.ic_app_video
        VOICE -> R.drawable.ic_app_mic
        STICKER -> R.drawable.ic_app_emoji
        DOCUMENT -> R.drawable.ic_app_folder
        CONTACT -> R.drawable.ic_app_user
        CALL -> R.drawable.ic_app_phone
        else -> R.drawable.ic_app_chat
    }
}
