package com.creatix.chatapp.call

/**
 * قواعد مقاعد المكالمة الجماعية، في مكان واحد نقي عشان تتختبر لوحدها.
 *
 * الفكرة: المقعد (عضو في members) ليه حالتين:
 *  - محجوز: اتبعتتله دعوة ومستنيين يرد، وليه وقت ينتهي.
 *  - مدخل (admitted): اتأكد إنه دخل فعلاً (اتفتحله توكن).
 * المقعد المدخل ما بيتشالش أبدًا بواسطة تفريغ الدعوات، عشان ما يتعادش استخدامه
 * وهو مستعمل. ده اللي بيخلي الحجز والدخول والتفرغ متنافيين: إما الدخول يكسب
 * (والمقعد يبقى مدخل ومحدش يقدر يشيله)، أو التفرغ يكسب (والمقعد يختفي فيفشل الدخول).
 */
object CallSeats {

    /** السقف: ٦ أشخاص في المكالمة معايا */
    const val MAX = 6

    /** الدعوة تنتهي بعد كده لو محدش رد */
    const val RESERVE_MS = 45_000L

    /** هل فيه مكان لعدد المقاعد المطلوب؟ */
    fun canReserve(currentMembers: Int, requested: Int): Boolean =
        requested > 0 && currentMembers >= 0 && currentMembers + requested <= MAX

    /**
     * الدخول مسموح لو: أنا عضو، ما دخلتش قبل كده، والوقت لسه في صالح الدعوة.
     * مستند قديم من غير وقت انتهاء بيتعامل كأن الدعوة مفتوحة.
     */
    fun canAdmit(isMember: Boolean, alreadyAdmitted: Boolean, reservedUntil: Long?, now: Long): Boolean {
        if (!isMember || alreadyAdmitted) return false
        if (reservedUntil == null) return true
        return now <= reservedUntil
    }

    /**
     * المقاعد اللي ينفع تتفرغ: محجوزة، مش مدخلة، والوقت بتاعها خلص.
     * أي مقعد مدخل بيتسيب زي ما هو مهما كان الوقت.
     */
    fun releasable(
        members: List<String>,
        admitted: Set<String>,
        requested: Collection<String>,
        reservedUntil: Map<String, Long>,
        now: Long
    ): List<String> = requested.filter { uid ->
        uid.isNotBlank() &&
            uid in members &&
            uid !in admitted &&
            (reservedUntil[uid] ?: Long.MAX_VALUE) <= now
    }

    /**
     * تحويل مكالمة فردية لمكالمة جماعية: القناة لازم تكون قناة المكالمة نفسها
     * (call_<الأصغر>_<الأكبر>) مش قناة أي حد تاني.
     */
    fun promotionChannelOk(myUid: String, peerUid: String, channel: String): Boolean {
        if (myUid.isBlank() || peerUid.isBlank() || channel.isBlank()) return false
        return channel == "call_" + listOf(myUid, peerUid).sorted().joinToString("_")
    }

    /**
     * توافق مع المستندات القديمة اللي اتكتبت بالنسخة المنشورة: لو مفيش حقل admitted
     * خالص، كل الأعضاء بيتعاملوا كمدخلين (يعني محدش بيتشال بالتفريغ).
     */
    fun admittedSet(raw: List<String>?, members: List<String>, fieldMissing: Boolean): Set<String> =
        if (fieldMissing) members.toSet() else (raw ?: emptyList()).toSet()

    /**
     * مين صاحب الرقم اللي دخل القناة: رقم أجورا بيتحول لحساب Firebase عن طريق
     * كشف المقاعد اللي راجع مع التوكن. لو الرقم مش في الكشف (مكالمة فردية قديمة)
     * بنستخدم الرقم نفسه زي الأول.
     */
    fun participantUid(agoraUid: Int, seats: Map<Int, String>): String =
        seats[agoraUid] ?: agoraUid.toString()

    /**
     * إعادة ترتيب المشاركين على حساباتهم بعد ما يوصل كشف المقاعد.
     * المدخل: مفتاح المشارك ← رقم أجورا بتاعه. المخرج: مفتاح المشارك ← حسابه.
     * أي رقم مش في الكشف بيفضل زي ما هو (مكالمة فردية أو مكالمة قديمة).
     */
    fun rekey(agoraByKey: Map<String, Int>, seats: Map<Int, String>): Map<String, String> =
        agoraByKey.entries.associate { (key, agora) ->
            key to (if (agora != 0) participantUid(agora, seats) else key)
        }
}
