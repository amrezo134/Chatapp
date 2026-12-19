package com.creatix.chatapp.util

/**
 * مكان الرسم المحروق (نص/خط) على كادر الفيديو قبل ما يتحرق.
 *
 * المستخدم بيرسم على الفيديو زي ما بيتعرض على الشاشة (بعد لف الموبايل)، لكن الـ Media3 بيبعت للمُرمِّز
 * كادر بالعرض الطبيعي وبيسجّل اللف في الملف نفسه. عشان كده بنقارن اتجاه كادر المُرمِّز باتجاه العرض:
 * - نفس الاتجاه: الرسم بيتحرق زي ما هو.
 * - متعاكس (فيديو مصوّر بالموبايل طولي): الرسم بيترسم بمقاس العرض وبعدها بيلف [OVERLAY_ROTATION_DEG]
 *   عشان يوصل للكادر بالاتجاه الصح.
 */
data class OverlayPlan(
    /** مقاس اللوحة اللي بيلف عليها الرسم في الآخر (= كادر الفيديو اللي المُرمِّز بيشوفه) */
    val canvasW: Int,
    val canvasH: Int,
    /** مقاس اللوحة اللي بنرسم عليها الأول (باتجاه العرض اللي المستخدم شايفه) */
    val artworkW: Int,
    val artworkH: Int,
    /** زاوية لف الرسم قبل ما يتحرق على الكادر (بالدرجات، موجب = مع عقارب الساعة) */
    val rotateDeg: Int
)

/** اتجاه لف الرسم لما كادر المُرمِّز يبقى متعاكس مع اتجاه العرض (سالب = عكس عقارب الساعة) */
const val OVERLAY_ROTATION_DEG = -90

fun overlayPlan(displayW: Int, displayH: Int, frameW: Int, frameH: Int): OverlayPlan {
    val dw = if (displayW > 0) displayW else 1
    val dh = if (displayH > 0) displayH else 1
    // من غير مقاس كادر (مفيش معلومات من المُرمِّز): بنفترض إن الكادر زي العرض، فمفيش لف
    val hasFrame = frameW > 0 && frameH > 0
    val fw = if (hasFrame) frameW else dw
    val fh = if (hasFrame) frameH else dh
    val framePortrait = fh > fw
    val displayPortrait = dh > dw
    return if (framePortrait == displayPortrait) {
        OverlayPlan(fw, fh, fw, fh, 0)
    } else {
        OverlayPlan(fw, fh, fh, fw, OVERLAY_ROTATION_DEG)
    }
}
